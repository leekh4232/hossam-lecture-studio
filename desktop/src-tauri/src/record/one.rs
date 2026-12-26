//! The one recording there may be at a time: from being opened to its file
//! being whole. Another begins only once the file of the one before is
//! closed, and the app quits only then.

use std::sync::{Condvar, Mutex, MutexGuard};

enum Now<T> {
    None,
    Opening,
    On(T),
    /// Its capture stops and its file is closed.
    Closing,
}

pub struct One<T> {
    now: Mutex<Now<T>>,
    changed: Condvar,
}

impl<T> Default for One<T> {
    fn default() -> Self {
        Self {
            now: Mutex::new(Now::None),
            changed: Condvar::new(),
        }
    }
}

impl<T> One<T> {
    fn set(&self, now: Now<T>) {
        *self.now.lock().unwrap() = now;
        self.changed.notify_all();
    }

    /// Takes the place for one about to be opened, or says why it is taken.
    pub fn begin(&self) -> Result<(), &'static str> {
        let mut now = self.now.lock().unwrap();
        match *now {
            Now::None => {
                *now = Now::Opening;
                Ok(())
            }
            Now::Closing => Err("앞의 녹화를 저장하고 있습니다. 저장이 끝난 뒤 다시 시작하세요"),
            _ => Err("이미 녹화하고 있습니다"),
        }
    }

    /// Puts what `begin` took the place for there; none when it could not be opened.
    pub fn opened(&self, made: Option<T>) {
        self.set(made.map_or(Now::None, Now::On));
    }

    /// Does `what` with the one going on, if one is.
    pub fn with<R>(&self, what: impl FnOnce(&mut T) -> R) -> Option<R> {
        match &mut *self.now.lock().unwrap() {
            Now::On(one) => Some(what(one)),
            _ => None,
        }
    }

    /// Takes the one going on to be closed; the place is free after `closed`.
    pub fn close(&self) -> Option<T> {
        let mut now = self.now.lock().unwrap();
        if !matches!(*now, Now::On(_)) {
            return None;
        }
        match std::mem::replace(&mut *now, Now::Closing) {
            Now::On(one) => Some(one),
            _ => None,
        }
    }

    pub fn closed(&self) {
        self.set(Now::None);
    }

    /// Waits until none is being closed.
    pub fn wait_closed(&self) {
        let now: MutexGuard<Now<T>> = self.now.lock().unwrap();
        drop(
            self.changed
                .wait_while(now, |now| matches!(now, Now::Closing))
                .unwrap(),
        );
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::sync::atomic::{AtomicBool, Ordering};
    use std::sync::Arc;
    use std::time::Duration;

    #[test]
    fn one_at_a_time() {
        let one = One::default();
        one.begin().unwrap();
        // pressed twice while the first is still opening
        assert!(one.begin().is_err());
        assert_eq!(one.close(), None);
        one.opened(Some(1));
        assert!(one.begin().is_err());
        assert_eq!(one.with(|n| *n), Some(1));
        assert_eq!(one.close(), Some(1));
        // its file is still being closed: neither ended twice nor another begun
        assert_eq!((one.close(), one.with(|n| *n)), (None, None));
        assert!(one.begin().is_err());
        one.closed();
        one.begin().unwrap();
        one.opened(None);
        one.begin().unwrap();
    }

    #[test]
    fn quitting_waits_for_the_file() {
        let one = Arc::new(One::default());
        one.wait_closed();
        one.begin().unwrap();
        one.opened(Some(()));
        one.close().unwrap();
        let whole = Arc::new(AtomicBool::new(false));
        let closing = {
            let (one, whole) = (one.clone(), whole.clone());
            std::thread::spawn(move || {
                std::thread::sleep(Duration::from_millis(100));
                whole.store(true, Ordering::SeqCst);
                one.closed();
            })
        };
        one.wait_closed();
        assert!(whole.load(Ordering::SeqCst));
        closing.join().unwrap();
    }
}
