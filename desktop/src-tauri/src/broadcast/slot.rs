//! The place of the one broadcast (mod.rs): a start puts it there once all of
//! it is made, unless that start was given up on meanwhile, stopped or too
//! slow, and the end takes it out and is waited for as the app quits. Each
//! start has a word of its own (`Turn`), so that a slow one given up on does
//! not come back to life with the start after it.

use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex, MutexGuard};
use std::thread::JoinHandle;
use std::time::{Duration, Instant};

/// One start: whether it was given up on.
#[derive(Clone, Default)]
pub struct Turn(Arc<AtomicBool>);

impl Turn {
    pub fn is_over(&self) -> bool {
        self.0.load(Ordering::Relaxed)
    }
}

pub struct Slot<T> {
    now: Mutex<Option<T>>,
    turn: Mutex<Turn>,
    ending: Mutex<Vec<JoinHandle<()>>>,
}

impl<T> Default for Slot<T> {
    fn default() -> Self {
        Self {
            now: Mutex::default(),
            turn: Mutex::default(),
            ending: Mutex::default(),
        }
    }
}

impl<T> Slot<T> {
    /// What is there. Not to be held while the system is waited for.
    pub fn lock(&self) -> MutexGuard<'_, Option<T>> {
        self.now.lock().unwrap()
    }

    /// A new start's word.
    pub fn begin(&self) -> Turn {
        let turn = Turn::default();
        *self.turn.lock().unwrap() = turn.clone();
        turn
    }

    /// Puts `made` there for the start `turn`; it comes back when that was given up on.
    pub fn put(&self, turn: &Turn, made: T) -> Result<(), T> {
        let mut now = self.lock();
        // under the lock: one given up on after this is taken out by `give_up`
        if turn.is_over() {
            return Err(made);
        }
        *now = Some(made);
        Ok(())
    }

    /// Gives up on the last start: what it has put there already, to be ended.
    pub fn give_up(&self) -> Option<T> {
        self.turn.lock().unwrap().0.store(true, Ordering::Relaxed);
        self.lock().take()
    }

    /// Runs `end` on a thread of its own, which `wait_ended` waits for.
    pub fn end(&self, end: impl FnOnce() + Send + 'static) {
        let mut ending = self.ending.lock().unwrap();
        ending.retain(|thread| !thread.is_finished());
        ending.push(std::thread::spawn(end));
    }

    /// Whether all being ended was within `most`.
    pub fn wait_ended(&self, most: Duration) -> bool {
        let until = Instant::now() + most;
        loop {
            let ended = |thread: &JoinHandle<()>| thread.is_finished();
            if self.ending.lock().unwrap().iter().all(ended) {
                return true;
            }
            if Instant::now() >= until {
                return false;
            }
            std::thread::sleep(Duration::from_millis(10));
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_start_given_up_on_does_not_come_back_with_the_next() {
        let slot = Slot::default();
        let slow = slot.begin();
        assert_eq!(slot.give_up(), None);
        let next = slot.begin();
        // what it made is its own to undo, and the next start goes on
        assert_eq!(slot.put(&slow, "slow"), Err("slow"));
        assert_eq!(slot.put(&next, "next"), Ok(()));
        assert!(!next.is_over());
        // one put there just before it is given up on is taken out
        assert_eq!(slot.give_up(), Some("next"));
        assert!(next.is_over() && slot.lock().is_none());
    }

    #[test]
    fn quitting_waits_for_what_is_being_ended() {
        let slot = Slot::<()>::default();
        assert!(slot.wait_ended(Duration::ZERO));
        let told = Arc::new(AtomicBool::new(false));
        let tells = told.clone();
        slot.end(move || {
            std::thread::sleep(Duration::from_millis(150));
            tells.store(true, Ordering::Relaxed);
        });
        assert!(!slot.wait_ended(Duration::from_millis(20)));
        assert!(slot.wait_ended(Duration::from_secs(5)) && told.load(Ordering::Relaxed));
    }
}
