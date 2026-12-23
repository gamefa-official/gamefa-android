//! The Persian dub from a TV's own speakers (owner 2026-12-23: "someone with an Android TV: the dub from the TV's
//! speaker, not the phone's; optional"). The TV app asks for the next voice and the answer waits for one (`/tv/voice`,
//! see `tv_server`): only a TV app that can play it asks, so the phone knows whether there is one, and speaks itself
//! whenever no TV took the line.

use std::sync::Mutex;
use std::time::{Duration, Instant, SystemTime, UNIX_EPOCH};

/// A TV that asked within this long can take a voice (its question waits `ANSWER_WITHIN`, then it asks again at once).
const READY_FOR: Duration = Duration::from_secs(2);
/// A voice nobody fetched within this long is not said on the TV any more (its line is over).
const FRESH: Duration = Duration::from_millis(1500);
/// How long the TV's question waits for a voice.
pub const ANSWER_WITHIN: Duration = Duration::from_secs(4);

#[derive(Default)]
pub struct TvVoice {
    asked: Mutex<Option<Instant>>,
    now: Mutex<Option<Said>>,
}

struct Said {
    n: u64,
    sound: Vec<u8>,
    speed: f32,
    at: Instant,
    taken: bool,
}

impl TvVoice {
    /// A TV asks (again and again while its question waits).
    pub fn ask(&self) {
        *self.asked.lock().unwrap() = Some(Instant::now());
    }

    /// Is a connected TV waiting for voices now?
    pub fn ready(&self) -> bool {
        self.asked.lock().unwrap().is_some_and(|t| t.elapsed() < READY_FOR)
    }

    /// Say this on the TV: its number, or 0 when no TV waits. Numbers only grow, over restarts of the app too (the TV
    /// sends back the last one it played).
    pub fn say(&self, sound: Vec<u8>, speed: f32) -> u64 {
        if sound.is_empty() || !self.ready() {
            return 0;
        }
        let clock = SystemTime::now().duration_since(UNIX_EPOCH).map(|d| d.as_millis() as u64).unwrap_or(1);
        let mut now = self.now.lock().unwrap();
        let n = clock.max(now.as_ref().map_or(0, |s| s.n) + 1);
        *now = Some(Said { n, sound, speed: speed.clamp(0.5, 2.0), at: Instant::now(), taken: false });
        n
    }

    /// The voice said after number `seen`, for a TV that asks: from now on it is that TV's to say.
    pub fn after(&self, seen: u64) -> Option<(u64, f32, Vec<u8>)> {
        let mut now = self.now.lock().unwrap();
        let s = now.as_mut().filter(|s| s.n > seen && s.at.elapsed() < FRESH)?;
        s.taken = true;
        Some((s.n, s.speed, s.sound.clone()))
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

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_voice_is_said_by_the_tv_or_by_the_phone_never_both() {
        let v = TvVoice::default();
        assert!(!v.ready());
        assert_eq!(v.say(vec![1], 1.0), 0, "no TV asks: the phone speaks");
        v.ask();
        assert!(v.ready());
        assert_eq!(v.say(vec![], 1.0), 0, "nothing to say");
        let a = v.say(vec![1, 2], 1.3);
        assert_eq!(v.after(0), Some((a, 1.3, vec![1, 2])));
        assert_eq!(v.after(a), None, "once");
        assert!(v.taken(a));
        let b = v.say(vec![3], 9.0);
        assert!(b > a, "numbers grow, also within one millisecond");
        assert!(!v.taken(b), "nobody took it: the phone speaks");
        assert_eq!(v.after(a), None, "and the TV does not any more");
    }
}
