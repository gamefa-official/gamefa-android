//! The Persian dub from a TV's own speakers (owner 2026-12-23: "someone with an Android TV: the dub from the TV's
//! speaker, not the phone's; optional"). The TV app asks for the next voice and the answer waits for one (`/tv/voice`,
//! see `tv_server`): only a TV app that can play it asks, so the phone knows whether there is one, and speaks itself
//! whenever no TV took the line.

use std::path::PathBuf;
use std::sync::Mutex;
use std::time::{Duration, Instant, SystemTime, UNIX_EPOCH};

/// A TV that asked within this long can take a voice (its question waits `ANSWER_WITHIN`, then it asks again at once).
const READY_FOR: Duration = Duration::from_secs(2);
/// A voice nobody fetched within this long is not said on the TV any more (its line is over).
const FRESH: Duration = Duration::from_millis(1500);
/// After the last line the phone wanted to say on a TV, its page keeps its speakers open this long.
const WANTED_FOR: Duration = Duration::from_secs(3600);
/// How long the TV's question waits for a voice.
pub const ANSWER_WITHIN: Duration = Duration::from_secs(4);

/// The voices given to a TV before their turn: so many are kept there (the TV app keeps as many: `KEEP` in its TvVoice).
pub const KEEP_AHEAD: usize = 16;

#[derive(Default)]
pub struct TvVoice {
    asked: Mutex<Option<Instant>>,
    /// when this phone last wanted a TV to speak
    wanted: Mutex<Option<Instant>>,
    now: Mutex<Option<Said>>,
    ahead: Mutex<Ahead>,
}

/// The next voices (owner 2026-12-27: "I do not want to be behind that other app in anything": the next voices are on the TV
/// before their turn, so a weak Wi-Fi does not delay them): the sound files that may be said soon, and what each TV has by now.
#[derive(Default)]
struct Ahead {
    soon: Vec<(String, PathBuf)>,
    /// (the TV's token and its run, what it has: the newest last)
    has: Vec<(String, Vec<String>)>,
}

/// A voice's name: its file's, without the folder and the ending.
fn name_of(file: &str) -> String {
    std::path::Path::new(file).file_stem().map(|s| s.to_string_lossy().into_owned()).unwrap_or_default()
}

/// A voice for a TV that asked: its number, its speed, its sound, and its name where the TV has the sound already.
#[derive(Debug, PartialEq)]
pub struct ForTv {
    pub n: u64,
    pub speed: f32,
    pub sound: Vec<u8>,
    pub name: Option<String>,
}

struct Said {
    n: u64,
    name: String,
    sound: Vec<u8>,
    speed: f32,
    at: Instant,
    taken: bool,
    /// the TVs it was given to: each once (F261)
    given: Vec<String>,
}

impl TvVoice {
    /// A TV asks (again and again while its question waits).
    pub fn ask(&self) {
        *self.asked.lock().unwrap() = Some(Instant::now());
    }

    /// This phone has a voice for a TV's speakers (its player chose them): is there a TV for it?
    pub fn want(&self) -> bool {
        *self.wanted.lock().unwrap() = Some(Instant::now());
        self.ready()
    }

    /// Does the phone's player want the dub from the TV? For a TV whose page speaks (`voice` in tv.json, web/tv-voice.js): it
    /// opens its speakers only then.
    pub fn wanted(&self) -> bool {
        self.wanted.lock().unwrap().is_some_and(|t| t.elapsed() < WANTED_FOR)
    }

    /// Is a connected TV waiting for voices now?
    pub fn ready(&self) -> bool {
        self.asked.lock().unwrap().is_some_and(|t| t.elapsed() < READY_FOR)
    }

    /// Say this on the TV: its number, or 0 when no TV waits. Numbers only grow, over restarts of the app too (the TV
    /// sends back the last one it played).
    pub fn say(&self, sound: Vec<u8>, speed: f32) -> u64 {
        self.say_named("", sound, speed)
    }

    /// The same, of a sound file of this device: a TV that has it already is only told its name.
    pub fn say_file(&self, file: &str, speed: f32) -> u64 {
        std::fs::read(file).map(|sound| self.say_named(&name_of(file), sound, speed)).unwrap_or(0)
    }

    fn say_named(&self, name: &str, sound: Vec<u8>, speed: f32) -> u64 {
        if sound.is_empty() || !self.ready() {
            return 0;
        }
        let clock = SystemTime::now().duration_since(UNIX_EPOCH).map(|d| d.as_millis() as u64).unwrap_or(1);
        let mut now = self.now.lock().unwrap();
        let n = clock.max(now.as_ref().map_or(0, |s| s.n) + 1);
        *now = Some(Said { n, name: name.into(), sound, speed: speed.clamp(0.5, 2.0), at: Instant::now(), taken: false, given: Vec::new() });
        n
    }

    /// The voice said after number `seen`, for a TV that asks: from now on it is that TV's to say.
    /// (F261, support #1748, "one line, three times, on the TV": the TV app before 1.0.22 could ask twice or three times at
    /// once, each question on its own, and said each answer: a TV, by its token, gets a voice once whatever it says it has)
    pub fn after(&self, tv: &str, run: &str, seen: u64) -> Option<ForTv> {
        let mut now = self.now.lock().unwrap();
        let s = now.as_mut().filter(|s| s.n > seen && s.at.elapsed() < FRESH && !s.given.iter().any(|t| t == tv))?;
        s.taken = true;
        s.given.push(tv.to_string());
        let has = !run.is_empty() && !s.name.is_empty() && self.ahead.lock().unwrap().has.iter().any(|(t, l)| *t == key(tv, run) && l.contains(&s.name));
        Some(ForTv { n: s.n, speed: s.speed, sound: if has { Vec::new() } else { s.sound.clone() }, name: has.then(|| s.name.clone()) })
    }

    /// The files that may be said soon, the likeliest first.
    pub fn soon(&self, files: &[String]) {
        self.ahead.lock().unwrap().soon = files.iter().take(KEEP_AHEAD / 2).map(|f| (name_of(f), PathBuf::from(f))).filter(|(n, _)| !n.is_empty()).collect();
    }

    /// The next sound to give this run of a TV's app before its turn: its name and bytes.
    pub fn next_ahead(&self, tv: &str, run: &str) -> Option<(String, Vec<u8>)> {
        let a = self.ahead.lock().unwrap();
        let k = key(tv, run);
        let has = a.has.iter().find(|(t, _)| *t == k).map(|(_, l)| l.as_slice()).unwrap_or_default();
        a.soon.iter().filter(|(n, _)| !has.contains(n)).find_map(|(n, f)| std::fs::read(f).ok().filter(|b| !b.is_empty()).map(|b| (n.clone(), b)))
    }

    /// It has reached the TV.
    pub fn got_ahead(&self, tv: &str, run: &str, name: &str) {
        let mut a = self.ahead.lock().unwrap();
        let k = key(tv, run);
        // (another run of the same TV's app: what the one before had is gone)
        let same_tv = key(tv, "");
        a.has.retain(|(t, _)| *t == k || !t.starts_with(&same_tv));
        match a.has.iter_mut().find(|(t, _)| *t == k) {
            Some((_, l)) => {
                l.push(name.into());
                if l.len() > KEEP_AHEAD {
                    l.remove(0);
                }
            }
            None => a.has.push((k, vec![name.into()])),
        }
    }

    /// A TV that was told a name but has not got it after all: the sound of voice `n`.
    pub fn sound_of(&self, n: u64) -> Option<Vec<u8>> {
        self.now.lock().unwrap().as_ref().filter(|s| s.n == n).map(|s| s.sound.clone())
    }

    /// The answer with voice `n` did not reach this TV: it may ask for it again.
    pub fn lost(&self, tv: &str, n: u64) {
        if let Some(s) = self.now.lock().unwrap().as_mut().filter(|s| s.n == n) {
            s.given.retain(|t| t != tv);
        }
    }

    /// Did a TV take voice `n`? If not, it is called off here: the phone says it, and never both.
    pub fn taken(&self, n: u64) -> bool {
        let mut now = self.now.lock().unwrap();
        match now.as_ref() {
            Some(s) if s.n == n && !s.taken => {
                *now = None;
                false
            }
            Some(s) => s.n >= n,
            None => false,
        }
    }
}

fn key(tv: &str, run: &str) -> String {
    format!("{tv}\n{run}")
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn the_next_voices_are_on_the_tv_before_their_turn() {
        let dir = std::env::temp_dir().join(format!("vit-ahead-{}", uuid::Uuid::new_v4().simple()));
        std::fs::create_dir_all(&dir).unwrap();
        let file = |n: &str, b: &[u8]| {
            let f = dir.join(format!("{n}.m4a"));
            std::fs::write(&f, b).unwrap();
            f.to_string_lossy().into_owned()
        };
        let (a, b) = (file("aa", &[1, 2]), file("bb", &[3]));
        let v = TvVoice::default();
        assert!(v.next_ahead("tv", "r1").is_none(), "nothing is coming yet");
        v.soon(&[dir.join("gone.m4a").to_string_lossy().into_owned(), a.clone(), b.clone()]);
        assert_eq!(v.next_ahead("tv", "r1"), Some(("aa".into(), vec![1, 2])), "a file trimmed meanwhile is passed over");
        assert_eq!(v.next_ahead("tv", "r1").unwrap().0, "aa", "not said to have arrived: again");
        v.got_ahead("tv", "r1", "aa");
        assert_eq!(v.next_ahead("tv", "r1"), Some(("bb".into(), vec![3])));
        v.ask();
        // the one it has: its name only; the one it has not: the sound
        let n = v.say_file(&a, 1.0);
        assert_eq!(v.after("tv", "r1", 0), Some(ForTv { n, speed: 1.0, sound: vec![], name: Some("aa".into()) }));
        assert_eq!(v.sound_of(n), Some(vec![1, 2]), "lost on the TV after all");
        assert!(v.taken(n));
        let n = v.say_file(&b, 1.0);
        assert_eq!(v.after("tv", "r1", 0).map(|x| (x.sound, x.name)), Some((vec![3], None)));
        // a TV app from before (no run), and the app opened anew: the whole sound
        assert_eq!(v.after("old tv", "", 0).map(|x| (x.sound, x.name)), Some((vec![3], None)));
        let m = v.say_file(&a, 1.0);
        assert_eq!(v.after("tv", "r2", n).map(|x| (x.n, x.sound, x.name)), Some((m, vec![1, 2], None)));
        v.got_ahead("tv", "r2", "bb");
        assert_eq!(v.next_ahead("tv", "r2").unwrap().0, "aa");
        // as many as the TV keeps: the oldest is forgotten on both sides
        for i in 0..KEEP_AHEAD {
            v.got_ahead("tv", "r2", &format!("n{i}"));
        }
        v.soon(&[b]);
        assert_eq!(v.next_ahead("tv", "r2").unwrap().0, "bb");
        let _ = std::fs::remove_dir_all(dir);
    }

    #[test]
    fn a_voice_is_said_by_the_tv_or_by_the_phone_never_both() {
        let v = TvVoice::default();
        assert!(!v.ready());
        assert_eq!(v.say(vec![1], 1.0), 0, "no TV asks: the phone speaks");
        v.ask();
        assert!(v.ready());
        assert_eq!(v.say(vec![], 1.0), 0, "nothing to say");
        let a = v.say(vec![1, 2], 1.3);
        assert_eq!(v.after("tv", "", 0), Some(ForTv { n: a, speed: 1.3, sound: vec![1, 2], name: None }));
        assert_eq!(v.after("tv", "", a), None, "once");
        assert!(v.taken(a));
        let b = v.say(vec![3], 9.0);
        assert!(b > a, "numbers grow, also within one millisecond");
        assert!(!v.taken(b), "nobody took it: the phone speaks");
        assert_eq!(v.after("tv", "", a), None, "and the TV does not any more");
    }

    #[test]
    fn f261_a_tv_that_asks_three_times_at_once_gets_a_voice_once() {
        let v = TvVoice::default();
        v.ask();
        let a = v.say(vec![1], 1.0);
        assert!(v.after("tv", "", 0).is_some());
        assert_eq!(v.after("tv", "", 0), None, "its second question");
        assert_eq!(v.after("tv", "", a - 1), None, "and its third");
        assert!(v.after("another tv", "", 0).is_some(), "another TV says it too");
        v.lost("tv", a);
        assert!(v.after("tv", "", 0).is_some(), "the answer was lost on the way: again");
        assert!(v.taken(a));
        let b = v.say(vec![2], 1.0);
        assert_eq!(v.after("tv", "", a).map(|x| x.n), Some(b), "the next voice comes as always");
    }
}
