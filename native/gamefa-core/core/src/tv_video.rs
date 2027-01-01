//! The game's own picture and sound for a TV that lets no page or app show its HDMI input (Hisense's VIDAA; owner 2027-01-01:
//! "build the VIDAA one, with a phone"): the phone is connected to the console anyway, so what it gets (H.264 and Opus, as
//! the console sends them) goes on to the TV's browser as it is, nothing decoded or encoded again, and the page (web/vidaa.html)
//! puts the translations over it.
//!
//! The player gives each picture and each bit of sound (`picture`, `sound`); `/tv/video` and `/tv/sound` give them to the page
//! as an endless fragmented MP4, which every browser with Media Source Extensions plays. Nothing is kept while no TV watches.

use std::collections::VecDeque;
use std::io::Write;
use std::net::TcpStream;
use std::sync::atomic::{AtomicBool, AtomicUsize, Ordering};
use std::sync::{Arc, Condvar, Mutex, MutexGuard};
use std::time::{Duration, Instant};

/// So much of the past is kept for a TV whose Wi-Fi stops for a moment; one that is further behind goes on at a whole picture.
const KEEP: Duration = Duration::from_millis(1500);
const KEEP_BYTES: usize = 12 << 20;
/// A TV that takes nothing for this long is gone.
const WRITE_WITHIN: Duration = Duration::from_secs(5);
/// No picture for this long: the answer ends (the page asks again).
const QUIET: Duration = Duration::from_secs(8);
/// A whole picture is asked for again after this long without one.
const ASK_AGAIN: Duration = Duration::from_millis(700);
/// Time units in a second, of the picture and of the sound.
const VIDEO_SCALE: u32 = 90_000;
const SOUND_SCALE: u32 = 48_000;

/// One piece as the console sent it: when it came (since the clock's start), and for a picture whether it is a whole one.
struct Piece {
    n: u64,
    at: Duration,
    whole: bool,
    bytes: Arc<Vec<u8>>,
}

#[derive(Default)]
struct Line {
    pieces: VecDeque<Piece>,
    bytes: usize,
    n: u64,
}

impl Line {
    fn push(&mut self, at: Duration, whole: bool, bytes: Vec<u8>) {
        self.n += 1;
        self.bytes += bytes.len();
        self.pieces.push_back(Piece { n: self.n, at, whole, bytes: Arc::new(bytes) });
        while self.pieces.front().is_some_and(|p| self.bytes > KEEP_BYTES || at.saturating_sub(p.at) > KEEP) {
            self.bytes -= self.pieces.pop_front().map_or(0, |p| p.bytes.len());
        }
    }

    fn clear(&mut self) {
        self.pieces.clear();
        self.bytes = 0;
    }
}

#[derive(Default)]
struct State {
    /// the picture's parameter sets (SPS, PPS), without their start codes
    sets: Option<(Vec<u8>, Vec<u8>)>,
    /// the console sends H.265, which most of these browsers cannot play
    h265: bool,
    size: (u32, u32),
    video: Line,
    /// channels, samples in a second, samples in a piece
    opus: Option<(u8, u32, u32)>,
    sound: Line,
    /// counts the streams: the answer of an older one ends
    run: u64,
    last: Option<Instant>,
    asked: Option<Instant>,
}

pub struct TvVideo {
    start: Instant,
    state: Mutex<State>,
    news: Condvar,
    watching: AtomicUsize,
    listening: AtomicUsize,
    want_whole: AtomicBool,
}

/// What the page is told before it opens the picture (`/tv/video.json`).
#[derive(Debug, PartialEq, serde::Serialize)]
pub struct About {
    /// pictures come from the console now
    pub on: bool,
    /// "avc1.64002a", or "h265"
    pub codec: String,
    pub width: u32,
    pub height: u32,
    pub sound: bool,
}

/// The one stream of this device (the player's native code has no engine to give it to).
pub fn shared() -> &'static TvVideo {
    static ONE: std::sync::OnceLock<TvVideo> = std::sync::OnceLock::new();
    ONE.get_or_init(TvVideo::new)
}

impl TvVideo {
    pub fn new() -> TvVideo {
        TvVideo {
            start: Instant::now(),
            state: Mutex::default(),
            news: Condvar::new(),
            watching: AtomicUsize::new(0),
            listening: AtomicUsize::new(0),
            want_whole: AtomicBool::new(false),
        }
    }

    fn lock(&self) -> MutexGuard<'_, State> {
        self.state.lock().unwrap_or_else(|e| e.into_inner())
    }

    /// A new connection to the console: what there was is over.
    pub fn begin(&self, width: u32, height: u32, h265: bool) {
        let mut s = self.lock();
        *s = State { size: (width, height), h265, run: s.run + 1, ..Default::default() };
        self.news.notify_all();
    }

    /// The connection to the console is over.
    pub fn end(&self) {
        self.begin(0, 0, false);
    }

    /// One picture from the console (Annex B, as it came; the parameter sets come as one of their own, or before a whole
    /// picture). True: a TV waits for a whole picture, the console is to be asked for one.
    pub fn picture(&self, buf: &[u8]) -> bool {
        let at = self.start.elapsed();
        let mut s = self.lock();
        s.last = Some(Instant::now());
        if s.h265 {
            return false;
        }
        let watched = self.watching.load(Ordering::Relaxed) > 0;
        // (nobody watches: only the parameter sets are looked for, in the small pieces they come in)
        if !watched && s.sets.is_some() && buf.len() > 2048 {
            s.video.clear();
            return false;
        }
        let (mut sps, mut pps, mut whole, mut out) = (None, None, false, Vec::with_capacity(if watched { buf.len() + 16 } else { 0 }));
        for unit in units(buf) {
            match unit.first().map(|b| b & 0x1f) {
                Some(7) => sps = Some(unit.to_vec()),
                Some(8) => pps = Some(unit.to_vec()),
                // (the delimiter of a picture is no part of it in an MP4)
                Some(9) | None => {}
                Some(kind) => {
                    whole |= kind == 5;
                    if watched {
                        out.extend_from_slice(&(unit.len() as u32).to_be_bytes());
                        out.extend_from_slice(unit);
                    }
                }
            }
        }
        if let (Some(a), Some(b)) = (sps, pps) {
            if s.sets.as_ref().is_none_or(|(x, y)| *x != a || *y != b) {
                // (another size: a page that plays the old one starts again)
                if s.sets.is_some() {
                    s.run += 1;
                    s.video.clear();
                }
                s.sets = Some((a, b));
            }
        }
        if !watched || out.is_empty() {
            return false;
        }
        s.video.push(at, whole, out);
        self.news.notify_all();
        if whole {
            self.want_whole.store(false, Ordering::Relaxed);
            s.asked = None;
            return false;
        }
        let ask = self.want_whole.load(Ordering::Relaxed) && s.asked.is_none_or(|t| t.elapsed() > ASK_AGAIN);
        if ask {
            s.asked = Some(Instant::now());
        }
        ask
    }

    /// How the sound comes: channels, samples in a second, samples in a piece.
    pub fn sound_is(&self, channels: u8, rate: u32, frame: u32) {
        self.lock().opus = Some((channels, rate, frame));
    }

    /// One piece of the game's sound (Opus). True: a TV plays it, this device stays silent.
    pub fn sound(&self, buf: &[u8]) -> bool {
        if self.listening.load(Ordering::Relaxed) == 0 {
            return false;
        }
        let at = self.start.elapsed();
        self.lock().sound.push(at, true, buf.to_vec());
        self.news.notify_all();
        true
    }

    pub fn about(&self) -> About {
        let s = self.lock();
        let on = s.last.is_some_and(|t| t.elapsed() < Duration::from_secs(3)) && (s.sets.is_some() || s.h265);
        let codec = match &s.sets {
            _ if s.h265 => "h265".to_string(),
            Some((sps, _)) if sps.len() > 3 => format!("avc1.{:02x}{:02x}{:02x}", sps[1], sps[2], sps[3]),
            _ => String::new(),
        };
        About { on, codec, width: s.size.0, height: s.size.1, sound: s.opus.is_some_and(|o| o.1 == SOUND_SCALE) }
    }

    /// For the report to the support.
    pub fn told(&self) -> String {
        let a = self.about();
        format!("{} {} {}x{} tvs={} sound={}", if a.on { "on" } else { "off" }, a.codec, a.width, a.height, self.watching.load(Ordering::Relaxed), self.listening.load(Ordering::Relaxed))
    }

    /// A TV is connected to the picture now.
    pub fn watched(&self) -> bool {
        self.watching.load(Ordering::Relaxed) > 0
    }

    /// The pieces after number `seen`, waiting for the next one; None: the stream is over (or another began).
    fn after(&self, run: u64, seen: u64, sound: bool) -> Option<Vec<(u64, Duration, bool, Arc<Vec<u8>>)>> {
        let start = Instant::now();
        let mut s = self.lock();
        loop {
            if s.run != run {
                return None;
            }
            let line = if sound { &s.sound } else { &s.video };
            if line.n > seen {
                return Some(line.pieces.iter().filter(|p| p.n > seen).map(|p| (p.n, p.at, p.whole, p.bytes.clone())).collect());
            }
            if start.elapsed() > QUIET {
                return None;
            }
            s = self.news.wait_timeout(s, Duration::from_millis(500)).unwrap_or_else(|e| e.into_inner()).0;
        }
    }

    /// `/tv/video`: the picture, from the next whole one on, until the TV goes.
    pub fn send_video(&self, mut to: TcpStream) {
        let _here = Here::new(&self.watching);
        self.want_whole.store(true, Ordering::Relaxed);
        let begun = Instant::now();
        let (run, sets, size) = loop {
            let s = self.lock();
            if let (Some(x), false) = (&s.sets, s.h265) {
                break (s.run, x.clone(), s.size);
            }
            drop(s);
            if begun.elapsed() > QUIET {
                return refuse(to);
            }
            std::thread::sleep(Duration::from_millis(50));
        };
        if !opened(&mut to, "video/mp4") || to.write_all(&head_of_video(&sets.0, &sets.1, size)).is_err() {
            return;
        }
        // (from what is kept: a page that lost the connection for a moment does not wait for the console)
        let (mut seen, mut part, mut clock, mut started) = (0, 0u32, Clock::new(VIDEO_SCALE), false);
        while let Some(pieces) = self.after(run, seen, false) {
            // what this TV missed is gone: nothing can be shown before the next whole picture
            if started && pieces.first().is_some_and(|p| p.0 > seen + 1) {
                started = false;
            }
            if !started {
                match pieces.iter().rposition(|p| p.2) {
                    Some(_) => started = true,
                    None => {
                        self.want_whole.store(true, Ordering::Relaxed);
                        seen = pieces.last().map_or(seen, |p| p.0);
                        continue;
                    }
                }
                let from = pieces.iter().rposition(|p| p.2).unwrap_or(0);
                if !self.write_video(&mut to, &pieces[from..], &mut part, &mut clock) {
                    return;
                }
            } else if !self.write_video(&mut to, &pieces, &mut part, &mut clock) {
                return;
            }
            seen = pieces.last().map_or(seen, |p| p.0);
        }
    }

    fn write_video(&self, to: &mut TcpStream, pieces: &[(u64, Duration, bool, Arc<Vec<u8>>)], part: &mut u32, clock: &mut Clock) -> bool {
        pieces.iter().all(|(_, at, whole, bytes)| {
            *part += 1;
            let (time, lasts) = clock.next(*at);
            to.write_all(&fragment(*part, time, &[(lasts, bytes.as_slice())], *whole)).is_ok()
        })
    }

    /// `/tv/sound`: the game's sound, as it comes, a few pieces at a time.
    pub fn send_sound(&self, mut to: TcpStream) {
        let (run, opus) = {
            let s = self.lock();
            (s.run, s.opus)
        };
        let Some((channels, SOUND_SCALE, frame)) = opus else { return refuse(to) };
        if !opened(&mut to, "audio/mp4") || to.write_all(&head_of_sound(channels)).is_err() {
            return;
        }
        let _here = Here::new(&self.listening);
        let mut seen = self.lock().sound.n;
        let (mut part, mut time) = (0u32, None::<u64>);
        let mut group: Vec<(Duration, Arc<Vec<u8>>)> = Vec::new();
        while let Some(pieces) = self.after(run, seen, true) {
            for (n, at, _, bytes) in pieces {
                seen = n;
                group.push((at, bytes));
                if group.len() < 3 {
                    continue;
                }
                // without a gap while it keeps up with the clock; after one, where the clock is
                let real = scaled(group[0].0, SOUND_SCALE);
                let t = match time {
                    Some(t) if real.abs_diff(t) < SOUND_SCALE as u64 / 8 => t,
                    Some(t) => real.max(t),
                    None => real,
                };
                part += 1;
                let samples: Vec<(u32, &[u8])> = group.iter().map(|(_, b)| (frame, b.as_slice())).collect();
                if to.write_all(&fragment(part, t, &samples, true)).is_err() {
                    return;
                }
                time = Some(t + frame as u64 * group.len() as u64);
                group.clear();
            }
        }
    }
}

impl Default for TvVideo {
    fn default() -> Self {
        Self::new()
    }
}

/// Counts a TV while its answer runs.
struct Here<'a>(&'a AtomicUsize);

impl Here<'_> {
    fn new(n: &AtomicUsize) -> Here<'_> {
        n.fetch_add(1, Ordering::Relaxed);
        Here(n)
    }
}

impl Drop for Here<'_> {
    fn drop(&mut self) {
        self.0.fetch_sub(1, Ordering::Relaxed);
    }
}

fn opened(to: &mut TcpStream, mime: &str) -> bool {
    let _ = to.set_nodelay(true);
    let _ = to.set_write_timeout(Some(WRITE_WITHIN));
    let head = format!("HTTP/1.1 200 OK\r\nContent-Type: {mime}\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nConnection: close\r\n\r\n");
    to.write_all(head.as_bytes()).is_ok()
}

fn refuse(to: TcpStream) {
    crate::net::respond(to, "503 Service Unavailable", "text/plain", b"no picture");
}

fn scaled(t: Duration, scale: u32) -> u64 {
    (t.as_secs_f64() * scale as f64) as u64
}

/// The times of the pictures: evenly, as the console draws them, not as the Wi-Fi brings them; drawn slowly to the real time,
/// and at once when they are far from it (pictures lost, the console asleep).
struct Clock {
    scale: u32,
    next: Option<f64>,
    step: f64,
    last: Option<Duration>,
}

impl Clock {
    fn new(scale: u32) -> Clock {
        Clock { scale, next: None, step: scale as f64 / 60.0, last: None }
    }

    /// The time of a picture that came at `at`, and how long it is shown.
    fn next(&mut self, at: Duration) -> (u64, u32) {
        let (real, scale) = (at.as_secs_f64() * self.scale as f64, self.scale as f64);
        if let Some(last) = self.last {
            let between = at.saturating_sub(last).as_secs_f64() * scale;
            if between < scale / 5.0 {
                self.step += (between - self.step) * 0.05;
            }
        }
        self.last = Some(at);
        let t = match self.next {
            Some(n) if (real - n).abs() < scale * 0.12 => n + (real - n) * 0.05,
            Some(n) => real.max(n),
            None => real,
        };
        self.next = Some(t + self.step);
        (t as u64, self.step.max(1.0) as u32)
    }
}

/// The units of an Annex B buffer (after 00 00 01 or 00 00 00 01).
fn units(buf: &[u8]) -> Vec<&[u8]> {
    let (mut out, mut from, mut i) = (Vec::new(), None::<usize>, 0);
    while i + 3 <= buf.len() {
        // (a start code has its 1 at the end: a byte above 1 there skips three)
        if buf[i + 2] > 1 {
            i += 3;
        } else if buf[i] == 0 && buf[i + 1] == 0 && buf[i + 2] == 1 {
            if let Some(f) = from {
                out.push(trimmed(&buf[f..i]));
            }
            from = Some(i + 3);
            i += 3;
        } else {
            i += 1;
        }
    }
    if let Some(f) = from {
        out.push(trimmed(&buf[f..]));
    }
    out.retain(|u| !u.is_empty());
    out
}

fn trimmed(u: &[u8]) -> &[u8] {
    &u[..u.iter().rposition(|b| *b != 0).map_or(0, |i| i + 1)]
}

fn boxed(name: &[u8; 4], parts: &[&[u8]]) -> Vec<u8> {
    let size = 8 + parts.iter().map(|p| p.len()).sum::<usize>();
    let mut out = Vec::with_capacity(size);
    out.extend_from_slice(&(size as u32).to_be_bytes());
    out.extend_from_slice(name);
    parts.iter().for_each(|p| out.extend_from_slice(p));
    out
}

/// `moov` of a stream with one track and no end.
fn head_of(scale: u32, size: (u32, u32), handler: &[u8; 4], media: &[u8], entry: &[u8], brand: &[u8; 4]) -> Vec<u8> {
    let be = |v: u32| v.to_be_bytes();
    const MATRIX: [u8; 36] = [0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0x40, 0, 0, 0];
    let ftyp = boxed(b"ftyp", &[b"iso5", &be(0x200), b"iso5", b"iso6", b"mp41", brand]);
    let mvhd = boxed(b"mvhd", &[&[0; 12], &be(1000), &[0; 4], &be(0x10000), &[1, 0], &[0; 10], &MATRIX, &[0; 24], &be(2)]);
    let volume: [u8; 2] = if handler == b"soun" { [1, 0] } else { [0, 0] };
    let tkhd = boxed(b"tkhd", &[&be(3), &[0; 8], &be(1), &[0; 8], &[0; 8], &[0; 4], &volume, &[0; 2], &MATRIX, &be(size.0 << 16), &be(size.1 << 16)]);
    // (the language: "und")
    let mdhd = boxed(b"mdhd", &[&[0; 12], &be(scale), &[0; 4], &[0x55, 0xc4, 0, 0]]);
    let hdlr = boxed(b"hdlr", &[&[0; 8], handler, &[0; 12], b"gamefa\0"]);
    let dinf = boxed(b"dinf", &[&boxed(b"dref", &[&[0; 4], &be(1), &boxed(b"url ", &[&be(1)])])]);
    let stsd = boxed(b"stsd", &[&[0; 4], &be(1), entry]);
    let stbl = boxed(b"stbl", &[&stsd, &boxed(b"stts", &[&[0; 8]]), &boxed(b"stsc", &[&[0; 8]]), &boxed(b"stsz", &[&[0; 12]]), &boxed(b"stco", &[&[0; 8]])]);
    let mdia = boxed(b"mdia", &[&mdhd, &hdlr, &boxed(b"minf", &[media, &dinf, &stbl])]);
    let mvex = boxed(b"mvex", &[&boxed(b"trex", &[&[0; 4], &be(1), &be(1), &[0; 12]])]);
    let moov = boxed(b"moov", &[&mvhd, &boxed(b"trak", &[&tkhd, &mdia]), &mvex]);
    [ftyp, moov].concat()
}

fn head_of_video(sps: &[u8], pps: &[u8], size: (u32, u32)) -> Vec<u8> {
    let side = |v: u32| (v as u16).to_be_bytes();
    let short = |n: usize| (n as u16).to_be_bytes();
    let mut avcc = vec![1, sps[1], sps[2], sps[3], 0xff, 0xe1];
    avcc.extend_from_slice(&short(sps.len()));
    avcc.extend_from_slice(sps);
    avcc.push(1);
    avcc.extend_from_slice(&short(pps.len()));
    avcc.extend_from_slice(pps);
    if [100, 110, 122, 144].contains(&sps[1]) {
        // (4:2:0, eight bits, as the consoles send H.264)
        avcc.extend_from_slice(&[0xfd, 0xf8, 0xf8, 0]);
    }
    let entry = boxed(
        b"avc1",
        &[&[0, 0, 0, 0, 0, 0, 0, 1], &[0; 16], &side(size.0), &side(size.1), &[0, 0x48, 0, 0, 0, 0x48, 0, 0], &[0; 4], &[0, 1], &[0; 32], &[0, 0x18, 0xff, 0xff], &boxed(b"avcC", &[&avcc])],
    );
    head_of(VIDEO_SCALE, size, b"vide", &boxed(b"vmhd", &[&[0, 0, 0, 1], &[0; 8]]), &entry, b"avc1")
}

fn head_of_sound(channels: u8) -> Vec<u8> {
    // (nothing to leave out at the start: the sound is taken from its middle)
    let dops = boxed(b"dOps", &[&[0, channels, 0, 0], &SOUND_SCALE.to_be_bytes(), &[0, 0, 0]]);
    let entry = boxed(b"Opus", &[&[0, 0, 0, 0, 0, 0, 0, 1], &[0; 8], &[0, channels, 0, 16], &[0; 4], &(SOUND_SCALE << 16).to_be_bytes(), &dops]);
    head_of(SOUND_SCALE, (0, 0), b"soun", &boxed(b"smhd", &[&[0; 8]]), &entry, b"mp42")
}

/// One fragment: its samples (how long each lasts, its bytes) from `time` on. `whole`: nothing before is needed to show it.
fn fragment(n: u32, time: u64, samples: &[(u32, &[u8])], whole: bool) -> Vec<u8> {
    let be = |v: u32| v.to_be_bytes();
    let flags: u32 = if whole { 0x0200_0000 } else { 0x0101_0000 };
    let mut run = Vec::with_capacity(samples.len() * 12);
    for (lasts, b) in samples {
        run.extend_from_slice(&be(*lasts));
        run.extend_from_slice(&be(b.len() as u32));
        run.extend_from_slice(&be(flags));
    }
    let moof = |at: u32| {
        // (trun: where the data is, and for each sample how long, how big, what kind)
        let trun = boxed(b"trun", &[&be(0x701), &be(samples.len() as u32), &be(at), &run]);
        let tfhd = boxed(b"tfhd", &[&be(0x20000), &be(1)]);
        let tfdt = boxed(b"tfdt", &[&be(0x0100_0000), &time.to_be_bytes()]);
        boxed(b"moof", &[&boxed(b"mfhd", &[&[0; 4], &be(n)]), &boxed(b"traf", &[&tfhd, &tfdt, &trun])])
    };
    let size = moof(0).len() as u32;
    let mut out = moof(size + 8);
    out.extend_from_slice(&be(8 + samples.iter().map(|s| s.1.len() as u32).sum::<u32>()));
    out.extend_from_slice(b"mdat");
    samples.iter().for_each(|s| out.extend_from_slice(s.1));
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn the_units_of_a_picture_are_found_with_both_start_codes() {
        let b = [0, 0, 0, 1, 0x67, 1, 2, 0, 0, 1, 0x68, 3, 0, 0, 0, 1, 0x65, 9, 0, 0, 3, 7];
        assert_eq!(units(&b), vec![&[0x67u8, 1, 2][..], &[0x68, 3], &[0x65, 9, 0, 0, 3, 7]]);
        assert!(units(&[1, 2, 3]).is_empty() && units(&[]).is_empty() && units(&[0, 0, 1]).is_empty());
    }

    #[test]
    fn nothing_is_kept_while_no_tv_watches_and_a_whole_picture_is_asked_for_when_one_does() {
        let v = TvVideo::new();
        v.begin(1280, 720, false);
        assert!(!v.about().on);
        assert!(!v.picture(&[0, 0, 0, 1, 0x67, 0x64, 0, 0x1f, 5, 0, 0, 0, 1, 0x68, 0xee, 1]));
        assert_eq!(v.about(), About { on: true, codec: "avc1.64001f".into(), width: 1280, height: 720, sound: false });
        let p = [0, 0, 0, 1, 0x41, 9, 9];
        assert!(!v.picture(&p) && v.lock().video.pieces.is_empty());
        assert!(!v.sound(&[1, 2]), "no TV: the phone plays the sound");
        let here = Here::new(&v.watching);
        v.want_whole.store(true, Ordering::Relaxed);
        assert!(v.picture(&p), "asked for at once");
        assert!(!v.picture(&p), "not again at every picture");
        assert!(!v.picture(&[0, 0, 0, 1, 0x65, 1]) && v.lock().video.pieces.back().unwrap().whole);
        assert!(!v.picture(&p), "it came");
        drop(here);
        assert!(!v.watched());
        // another console: what there was is over
        let run = v.lock().run;
        v.begin(1920, 1080, true);
        assert!(v.after(run, 0, false).is_none() && !v.picture(&p) && v.about().codec == "h265");
    }

    #[test]
    fn the_times_are_even_though_the_wifi_is_not() {
        let mut c = Clock::new(VIDEO_SCALE);
        let (mut last, mut worst) = (None::<u64>, 0i64);
        for i in 0..600u64 {
            // 30 a second, each up to 20 ms late
            let (t, _) = c.next(Duration::from_micros(i * 33_333 + (i * 7919 % 20) * 1000));
            if let Some(l) = last.filter(|_| i > 90) {
                assert!(t > l);
                worst = worst.max((t as i64 - l as i64 - 3000).abs());
            }
            last = Some(t);
        }
        assert!(worst < 250, "{worst}");
        // two seconds of nothing: at the real time again, not two seconds behind for ever
        let (t, _) = c.next(Duration::from_secs(22));
        assert_eq!(t, 22 * VIDEO_SCALE as u64);
    }
}
