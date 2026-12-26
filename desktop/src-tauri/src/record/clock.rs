//! The time line of a recording of Windows (win.rs): from `go`, less the
//! paused time and the time the computer slept, and which frames of the file
//! are due on it.

use std::ops::RangeInclusive;
use std::time::{Duration, Instant};

/// Nobody asks where the line is for so long but when the computer slept: the
/// frames' turns and the sounds' packets ask many times a second. Windows'
/// clock goes on in sleep, whose frames and silence would all be written at
/// once on waking.
const ASLEEP: Duration = Duration::from_secs(5);

#[derive(Default)]
pub struct Clock {
    pub go: Option<Instant>,
    paused_at: Option<Instant>,
    /// Left out of the line: paused or asleep.
    out: Duration,
    /// When the line was last asked for.
    asked: Option<Instant>,
}

impl Clock {
    pub fn go(&mut self, now: Instant) {
        self.go = Some(now);
        self.asked = Some(now);
    }

    pub fn pause(&mut self, now: Instant) {
        // what was slept before is left out by itself
        self.wake(now);
        self.paused_at.get_or_insert(now);
    }

    pub fn resume(&mut self, now: Instant) {
        if let Some(at) = self.paused_at.take() {
            self.out += now.saturating_duration_since(at);
            self.asked = Some(now);
        }
    }

    /// Leaves out the sleep the computer woke from, if it did.
    fn wake(&mut self, now: Instant) {
        if self.go.is_none() || self.paused_at.is_some() {
            return;
        }
        let since = self
            .asked
            .map_or(Duration::ZERO, |asked| now.saturating_duration_since(asked));
        if since > ASLEEP {
            self.out += since;
        }
        self.asked = self.asked.max(Some(now));
    }

    /// Where `at` is on the time line in seconds; none before go and while paused.
    pub fn line(&mut self, at: Instant) -> Option<f64> {
        self.wake(at);
        let go = self.go?;
        if self.paused_at.is_some() || at < go {
            return None;
        }
        Some((at - go).saturating_sub(self.out).as_secs_f64())
    }
}

/// The frames to write at `t` seconds of the line, `last` the last written
/// (-1 before the first): the one after the last while the line's is within
/// one of it, as the turns' jitter around half a frame would skip one and
/// repeat one; those up to the line's when turns were missed, a second of
/// them at most. The first picture stands from the start of the file on.
/// After frames left out (`skipped`), as the encoder was behind, the line's alone.
pub fn frames(t: f64, fps: u32, last: i64, skipped: bool) -> RangeInclusive<i64> {
    let due = (t * fps as f64).round() as i64;
    let n = if (due - last - 1).abs() < 2 {
        last + 1
    } else {
        due
    };
    let from = if last < 0 {
        0
    } else if skipped {
        n.max(last + 1)
    } else {
        (n - i64::from(fps)).max(last + 1)
    };
    from..=n
}

#[cfg(test)]
mod tests {
    use super::*;

    const SECOND: Duration = Duration::from_secs(1);

    #[test]
    fn leaves_out_pauses_and_sleep() {
        let start = Instant::now();
        let at = |seconds: f64| start + Duration::from_secs_f64(seconds);
        let mut clock = Clock::default();
        assert_eq!(clock.line(start), None);
        clock.go(start);
        for second in 1..=10 {
            assert_eq!(clock.line(at(second as f64)), Some(second as f64));
        }
        // ten minutes asleep: the file goes on where it was
        assert_eq!(clock.line(at(610.0)), Some(10.0));
        // the sounds' threads may ask with a time just before the one that woke it
        assert_eq!(clock.line(at(610.0) - SECOND / 100), Some(9.99));
        assert_eq!(clock.line(at(611.0)), Some(11.0));
        clock.pause(at(612.0));
        assert_eq!(clock.line(at(613.0)), None);
        // asleep while paused is paused, once
        clock.resume(at(1212.0));
        assert_eq!(clock.line(at(1213.0)), Some(13.0));
    }

    #[test]
    fn writes_every_frame_but_never_a_flood() {
        // the first picture from the start on
        assert_eq!(frames(0.1, 30, -1, false), 0..=3);
        // jitter around half a frame
        assert_eq!(frames(4.4 / 30.0, 30, 3, false), 4..=4);
        assert_eq!(frames(5.6 / 30.0, 30, 4, false), 5..=5);
        // a few turns missed are filled
        assert_eq!(frames(1.0, 30, 20, false), 21..=30);
        // a long stop is not
        assert_eq!(frames(600.0, 30, 30, false).count(), 31);
        // nor what the encoder could not take
        assert_eq!(frames(3.0, 30, 30, true), 90..=90);
        // nothing is due twice
        assert!(frames(1.0, 30, 31, false).is_empty());
    }
}
