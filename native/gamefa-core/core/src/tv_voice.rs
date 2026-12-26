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
    /// the TVs it was given to: each once (F261)
    given: Vec<String>,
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
        *now = Some(Said { n, sound, speed: speed.clamp(0.5, 2.0), at: Instant::now(), taken: false, given: Vec::new() });
        n
    }

    /// The voice said after number `seen`, for a TV that asks: from now on it is that TV's to say.
    /// (F261, support #1748, "one line, three times, on the TV": the TV app before 1.0.22 could ask twice or three times at
    /// once, each question on its own, and said each answer: a TV, by its token, gets a voice once whatever it says it has)
    pub fn after(&self, tv: &str, seen: u64) -> Option<(u64, f32, Vec<u8>)> {
        let mut now = self.now.lock().unwrap();
        let s = now.as_mut().filter(|s| s.n > seen && s.at.elapsed() < FRESH && !s.given.iter().any(|t| t == tv))?;
        s.taken = true;
        s.given.push(tv.to_string());
        Some((s.n, s.speed, s.sound.clone()))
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
        assert_eq!(v.after("tv", 0), Some((a, 1.3, vec![1, 2])));
        assert_eq!(v.after("tv", a), None, "once");
        assert!(v.taken(a));
        let b = v.say(vec![3], 9.0);
        assert!(b > a, "numbers grow, also within one millisecond");
        assert!(!v.taken(b), "nobody took it: the phone speaks");
        assert_eq!(v.after("tv", a), None, "and the TV does not any more");
    }

    #[test]
    fn f261_a_tv_that_asks_three_times_at_once_gets_a_voice_once() {
        let v = TvVoice::default();
        v.ask();
        let a = v.say(vec![1], 1.0);
        assert!(v.after("tv", 0).is_some());
        assert_eq!(v.after("tv", 0), None, "its second question");
        assert_eq!(v.after("tv", a - 1), None, "and its third");
        assert!(v.after("another tv", 0).is_some(), "another TV says it too");
        v.lost("tv", a);
        assert!(v.after("tv", 0).is_some(), "the answer was lost on the way: again");
        assert!(v.taken(a));
        let b = v.say(vec![2], 1.0);
        assert_eq!(v.after("tv", a).map(|x| x.0), Some(b), "the next voice comes as always");
    }
}
