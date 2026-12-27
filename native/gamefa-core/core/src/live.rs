//! What the overlays show right now, shared by the reading (engine.rs), the pages that draw the
//! overlays elsewhere (the TV page, tv_server.rs; on the desktop also the OBS page and the window's
//! overlays) and the list of recent lines for the phone page.

use std::collections::{HashMap, VecDeque};
use std::sync::Mutex;
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};

/// Menu text translations, for one target language (the translator's answers in another are dropped).
#[derive(Default)]
pub struct MenuCache {
    pub lang: String,
    pub map: HashMap<String, String>,
}

#[derive(Default)]
pub struct Live {
    /// A game page (a menu, a "mission failed" page …) is on screen; the full-window overlay shows it.
    pub screen_active: AtomicBool,
    /// Gamefa (owner 2026-12-23: "the player sets how long a subtitle stays"): the settings' gamefa_stay_s, in ms
    pub stay_ms: std::sync::atomic::AtomicU64,
    /// The profile screen currently shown (layout JSON) and its translated reason line, for windows
    /// that open after the screen appeared.
    pub screen: Mutex<Option<serde_json::Value>>,
    /// Where the game page on screen has text marked private (other players' names): x, y, w, h
    /// fractions. Snapshots leave it out.
    pub screen_private: Mutex<Vec<[f64; 4]>>,
    pub screen_reason: Mutex<serde_json::Value>,
    /// Area id -> {"en": ..., "ar": ...} currently shown by that area's overlay (for saved frames).
    pub on_screen: Mutex<HashMap<String, serde_json::Value>>,
    /// Gamefa PC 0.1.44: area id -> the last text OCR read there and what was left of it after the checks
    /// ({"read", "kept", "at"}), sent with a support message (owner 2026-11-24: the phone's messages in a car not
    /// translated, F022)
    pub last_read: Mutex<HashMap<String, serde_json::Value>>,
    /// Area id -> the full translation event now shown (segments, size, place), for the OBS and TV pages.
    pub shown: Mutex<HashMap<String, serde_json::Value>>,
    /// Area id -> the game's text seen there and not translated on screen yet: {"seq", "text_box",
    /// "game_box", "line_h"} (seq 0 = not sent to the translator yet). With the "over the game's
    /// text" look its black box goes up at once (Read Areas: "black box as soon as the text appears").
    pub covers: Mutex<HashMap<String, serde_json::Value>>,
    /// GTA VI's phone held up: where its screen is and its pieces' translations ({"screen", "pieces"};
    /// see engine::read_phone), for the overlay that draws them beside it.
    pub phone: Mutex<Option<serde_json::Value>>,
    /// When the phone was last seen (it goes a moment after it's put away).
    pub phone_seen: Mutex<Option<std::time::Instant>>,
    /// The phone's pieces as read before (see phone::steady).
    pub phone_pieces: Mutex<Vec<crate::phone::Seen>>,
    /// The phone's translations are up (its overlay window shows).
    pub phone_active: AtomicBool,
    /// (Gamefa, F207) when the phone's bubbles were last on the TV, and since when the first reading is waited for: see
    /// [`phone_once`]
    pub phone_twice: Mutex<(Option<std::time::Instant>, Option<std::time::Instant>)>,
    /// The game's buttons bottom right, translated (a pages script's `alongside` page: its layout), drawn
    /// beside whatever else is up.
    pub buttons: Mutex<Option<serde_json::Value>>,
    /// …and they're up (their overlay window shows).
    pub buttons_active: AtomicBool,
    /// GTA VI's message bubble at the bottom right as last read (see chat.rs): the picture of its box
    /// then (read again only when it changes), the box, and what was read.
    pub chat_read: Mutex<Option<(Vec<u8>, (u32, u32, u32, u32), Option<crate::chat::Bubble>)>>,
    /// GTA VI's help box's translation up now (helpbox.rs; the overlays draw it under the game's box), or None
    pub help: Mutex<Option<serde_json::Value>>,
    /// the help box as last read: the picture's fingerprint there then, and what was read
    pub help_read: Mutex<Option<crate::helpbox::Read>>,
    /// Pause-menu text translated by the translator this session: English -> translation, in one language.
    pub menu_cache: Mutex<MenuCache>,
    /// …and the menu text it couldn't translate (asked again later).
    pub menu_failed: Mutex<Vec<String>>,
    /// (F263) those the phone's own simple translation answered for, the server being slow: when, and how often
    pub menu_rough: Mutex<HashMap<String, (std::time::Instant, u8)>>,
    /// Recent translations for the home-network page, newest last, and their ids.
    pub live_log: Mutex<VecDeque<serde_json::Value>>,
    pub live_seq: AtomicU64,
    /// the target language for that page: {"code": "ar", "rtl": true}
    pub live_lang: Mutex<serde_json::Value>,
    /// the home-network server is running
    pub lan_running: AtomicBool,
    /// why the home-network server couldn't start listening
    pub lan_error: Mutex<Option<String>>,
    /// TVs connected to show the overlays (the VI Translator app on the TV), with their keys
    pub tvs: crate::tv::Tvs,
    /// the "Live translations" switch is off: the home-network page gets no lines meanwhile
    pub live_off: AtomicBool,
}

/// How many recent lines the page can fetch.
pub const KEEP: usize = 200;

/// Remember a line that was just shown, for the page.
/// `en_segments` and `segments`: the English and the translation with the game's button icons
/// (data URLs), for the page to draw them; `en` and "text" have 🎮 in their place.
pub fn push(live: &Live, area: &str, en: &str, en_segments: &[(String, Option<String>)], segments: &[(String, Option<String>)], at_ms: u64) {
    // "Live translations" switched off: the list pauses (and switching it back on doesn't dump what came
    // in meanwhile). Independent of the overlays: with this on, the list keeps filling with them off.
    if live.live_off.load(Ordering::Relaxed) {
        return;
    }
    let text: String = segments
        .iter()
        .map(|(t, c)| if c.as_deref().is_some_and(|c| c.starts_with("icon:")) { "🎮" } else { t.as_str() })
        .collect();
    if text.trim().is_empty() {
        return;
    }
    let id = live.live_seq.fetch_add(1, Ordering::Relaxed) + 1;
    let mut log = live.live_log.lock().unwrap();
    // the same line sent again with the game's colours (same area and start): the first goes
    log.retain(|l| !(l["area"] == area && l["at"] == at_ms));
    log.push_back(serde_json::json!({ "id": id, "at": at_ms, "area": area, "en": en, "text": text.trim(), "en_segs": en_segments, "segs": segments }));
    while log.len() > KEEP {
        log.pop_front();
    }
}

/// What a page needs to draw the overlays over the whole game picture (the TV page, and the
/// desktop's OBS page): where the areas are, their style, and what each shows now. Never settings
/// beyond that (keys, passwords) or the picture; private screen text is never in `screen` (it's
/// taken out before a page is shown).
pub fn overlay_state(cfg: &Mutex<crate::config::Config>, live: &Live) -> serde_json::Value {
    let (areas, style, profile_opts, overlays, lang) = {
        let c = cfg.lock().unwrap();
        (c.areas.clone(), c.style.clone(), c.profile_opts.clone(), c.overlays_enabled, c.target_lang.clone())
    };
    // (each area's effects as they apply: the player's own, else the game's default)
    let area_fx = cfg.lock().unwrap().fx_all();
    // (what's shown and the black boxes together: a translation comes and its box goes in one step, see
    // engine::hand_over — read apart, a page could get neither)
    let (shown, covers) = {
        let shown = live.shown.lock().unwrap();
        (shown.clone(), live.covers.lock().unwrap().clone())
    };
    serde_json::json!({
        "build": crate::net::build_id(),
        "areas": areas,
        "style": style,
        "profile_opts": profile_opts,
        // the header's Overlays switch: off = draw nothing
        "overlays": overlays,
        "lang": lang,
        "shown": shown,
        "covers": covers,
        "phone": live.phone.lock().unwrap().clone(),
        "help": live.help.lock().unwrap().clone(),
        "buttons": live.buttons.lock().unwrap().clone(),
        "area_fx": area_fx,
        "screen": live.screen.lock().unwrap().clone(),
        "reason": live.screen_reason.lock().unwrap().clone(),
        // this app serves the TV page to old TV browsers too (web/legacy/): an LG webOS 3 or 4 TV
        // app shows the translations only when it says so (an older app gives such a TV a page it
        // can't run)
        "legacy_page": true,
    })
}

/// (Gamefa, F207, support #1471, a player with an LG TV, 2026-12-23: "the phone's texts are in two places, the picture is
/// crowded"): GTA VI's phone in the hand is read twice, whole (its messages in bubbles beside it) and by the plain read
/// area `phone`, whose words stood in a dark box at the left as well. The TV draws one of them: the bubbles, and the box
/// only where there are none (a list of chats, an app's page). While the first reading of the phone is awaited the box
/// waits too, 5 s at most, and it does not come up for a moment when the bubbles go.
/// Only for the TV page: the phone's own screen shows the messages of the read area in a half of its own.
pub fn phone_once(live: &Live, state: &mut serde_json::Value, now: std::time::Instant) {
    let since = |t: &Option<std::time::Instant>| t.map(|t| now.saturating_duration_since(t));
    let (hide, wait) = {
        let p = &state["phone"];
        let some = |v: &serde_json::Value| v.as_array().is_some_and(|a| !a.is_empty());
        // (the kinds the page draws: renderPhoneRead in common.js)
        const DRAWN: [&str; 13] = ["msg", "me", "choice", "note", "card", "card_alone", "contact", "contact_alone", "link", "photo", "photo_in", "photo_me", "photo_alone"];
        let drawn = |i: &serde_json::Value| {
            let k = i["k"].as_str().unwrap_or("");
            DRAWN.contains(&k) && (i["text"].as_str().is_some_and(|t| !t.trim().is_empty()) || some(&i["emojis"]) || k.starts_with("photo"))
        };
        let up = p["chat"].is_object() || some(&p["pieces"]) || p["read"]["items"].as_array().is_some_and(|a| a.iter().any(drawn));
        (up, p["wait"] == true && p["list"] != true)
    };
    let mut at = live.phone_twice.lock().unwrap();
    if hide {
        *at = (Some(now), None);
    } else if wait {
        at.1.get_or_insert(now);
    } else {
        at.1 = None;
    }
    let waiting = wait && since(&at.1).is_some_and(|d| d < std::time::Duration::from_secs(5));
    if hide || waiting || since(&at.0).is_some_and(|d| d < std::time::Duration::from_secs(3)) {
        for what in ["shown", "covers"] {
            if let Some(m) = state[what].as_object_mut() {
                m.remove("phone");
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::config::Config;

    #[test]
    fn keeps_the_last_lines_with_icons_as_a_game_pad() {
        let live = Live::default();
        for i in 0..(KEEP + 5) {
            push(&live, "subtitles", &format!("Line {i}"), &[], &[(format!("سطر {i}"), None)], 1000 + i as u64);
        }
        let en_icon = [("Press ".into(), None), (String::new(), Some("icon:data:x".into()))];
        push(&live, "help", "Press 🎮", &en_icon, &[("اضغط ".into(), None), (String::new(), Some("icon:data:x".into()))], 9);
        push(&live, "help", "nothing", &[], &[(" ".into(), None)], 10); // blank: not kept
        let log = live.live_log.lock().unwrap();
        assert_eq!(log.len(), KEEP);
        assert_eq!(log.back().unwrap()["text"], "اضغط 🎮");
        // the icons themselves too, for the page to draw them in both lines
        assert_eq!(log.back().unwrap()["segs"][1][1], "icon:data:x");
        assert_eq!(log.back().unwrap()["en_segs"][1][1], "icon:data:x");
        let ids: Vec<u64> = log.iter().map(|l| l["id"].as_u64().unwrap()).collect();
        assert!(ids.windows(2).all(|w| w[0] < w[1]), "ids increase");
        assert_eq!(log.front().unwrap()["en"], "Line 6");
    }

    #[test]
    fn f207_the_phones_messages_are_on_the_tv_once() {
        use std::time::{Duration, Instant};
        let live = Live::default();
        let t0 = Instant::now();
        // (what the box shows at `s` seconds, with the phone read as `phone`)
        let boxed = |phone: serde_json::Value, s: f64| {
            let mut v = serde_json::json!({"shown": {"phone": {"ar": "x"}, "subtitles": {"ar": "y"}}, "covers": {"phone": {"seq": 0}}, "phone": phone});
            phone_once(&live, &mut v, t0 + Duration::from_secs_f64(s));
            assert!(v["shown"].get("subtitles").is_some(), "the subtitles are never touched");
            assert_eq!(v["shown"].get("phone").is_some(), v["covers"].get("phone").is_some());
            v["shown"].get("phone").is_some()
        };
        let wait = || serde_json::json!({"read": null, "wait": true, "list": false});
        let read = || serde_json::json!({"read": {"items": [{"k": "title", "text": "Lucia"}, {"k": "me", "text": "تقریباً رسیدیم."}]}, "wait": false, "list": false});
        // the phone comes up: its first reading is awaited, then its bubbles (the picture of #1471)
        assert!(!boxed(wait(), 0.0) && !boxed(wait(), 2.0) && !boxed(read(), 2.5) && !boxed(read(), 30.0));
        // put away: no box in the bubbles' place a moment later
        assert!(!boxed(serde_json::Value::Null, 31.0) && boxed(serde_json::Value::Null, 34.0));
        // a phone whose messages never come: the box after 5 s, not nothing
        assert!(!boxed(wait(), 40.0) && !boxed(wait(), 44.0) && boxed(wait(), 45.5));
        // a list of chats, or a page with nothing the bubbles draw: the box, as before
        assert!(boxed(serde_json::json!({"read": null, "wait": true, "list": true}), 60.0));
        assert!(boxed(serde_json::json!({"read": {"items": [{"k": "title", "text": "Contacts"}]}, "wait": false}), 61.0));
        // a message's bubble at the bottom right, and the phone read piece by piece
        assert!(!boxed(serde_json::json!({"chat": {"ar": "سلام"}}), 70.0));
        assert!(!boxed(serde_json::json!({"pieces": [{"ar": "سلام"}]}), 80.0));
    }

    #[test]
    fn the_tv_state_has_the_overlays_only() {
        let c = Mutex::new(Config { deepl_key: "secret-deepl-key".into(), claude_key: "secret-claude-key".into(), openai_key: "secret-openai-key".into(), ..Config::default() });
        let live = Live::default();
        let v = overlay_state(&c, &live);
        let text = v.to_string();
        assert!(!text.contains("secret-"), "{text}");
        for key in ["areas", "style", "shown", "screen", "overlays", "lang", "legacy_page"] {
            assert!(v.get(key).is_some(), "{key}");
        }
        assert!(v.get("status").is_none() && v.get("frame").is_none() && v.get("preview").is_none());
    }
}
