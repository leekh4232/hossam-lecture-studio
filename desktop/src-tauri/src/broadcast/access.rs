//! Who may watch a broadcast (docs/broadcast/ARCHITECTURE.md 「접속 제한」):
//! the address with its token, or the 6-digit code that gives a pass, both
//! made anew for each broadcast; the code shut for an address after 5 wrong
//! tries and made anew after 100 in all; the LAN's subnet only; 30 viewers.

use std::collections::{HashMap, HashSet};
use std::net::{IpAddr, Ipv4Addr};

pub const MAX_VIEWERS: usize = 30;
/// Wrong codes an address may try in a broadcast (a suggestion, unconfirmed).
const WRONG_PER_ADDRESS: u32 = 5;
/// Wrong codes in all before the code is made anew (a suggestion, unconfirmed).
const WRONG_IN_ALL: u32 = 100;

/// `count` random bytes as hex.
fn random_hex(count: usize) -> String {
    let mut bytes = vec![0u8; count];
    getrandom::fill(&mut bytes).expect("the system's random numbers");
    bytes.iter().map(|b| format!("{b:02x}")).collect()
}

/// Six random digits, each of the million as likely.
fn random_code() -> String {
    loop {
        let mut bytes = [0u8; 4];
        getrandom::fill(&mut bytes).expect("the system's random numbers");
        let n = u32::from_le_bytes(bytes);
        // the last, partial run of a million would make the low codes likelier
        if n < u32::MAX - u32::MAX % 1_000_000 {
            return format!("{:06}", n % 1_000_000);
        }
    }
}

/// A LAN adapter's subnet.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Subnet {
    pub addr: Ipv4Addr,
    pub prefix: u8,
}

impl Subnet {
    pub fn contains(&self, ip: IpAddr) -> bool {
        let IpAddr::V4(ip) = ip else { return false };
        let mask = match self.prefix {
            0 => 0,
            p => u32::MAX << (32 - p.min(32)),
        };
        u32::from(ip) & mask == u32::from(self.addr) & mask
    }
}

/// What a code tried gives.
#[derive(Debug, PartialEq, Eq)]
pub enum Tried {
    /// Right: the pass for `POST /whep`.
    Pass(String),
    Wrong,
    /// Wrong, and the code was made anew after too many wrong tries in all.
    Renewed,
    /// The address tried too many wrong codes.
    Shut,
}

pub struct Access {
    pub token: String,
    pub code: String,
    pub subnet: Subnet,
    passes: HashSet<String>,
    wrong: HashMap<IpAddr, u32>,
    wrong_in_all: u32,
}

impl Access {
    pub fn new(subnet: Subnet) -> Self {
        Self {
            token: random_hex(16),
            code: random_code(),
            subnet,
            passes: HashSet::new(),
            wrong: HashMap::new(),
            wrong_in_all: 0,
        }
    }

    /// The code `code` tried from `from`.
    pub fn try_code(&mut self, from: IpAddr, code: &str) -> Tried {
        let wrong = self.wrong.entry(from).or_default();
        if *wrong >= WRONG_PER_ADDRESS {
            return Tried::Shut;
        }
        if code.trim() == self.code {
            let pass = random_hex(16);
            self.passes.insert(pass.clone());
            return Tried::Pass(pass);
        }
        *wrong += 1;
        self.wrong_in_all += 1;
        if self.wrong_in_all >= WRONG_IN_ALL {
            self.code = random_code();
            self.wrong_in_all = 0;
            return Tried::Renewed;
        }
        Tried::Wrong
    }

    /// Whether `key` is the token or a pass given for the code.
    pub fn admits(&self, key: &str) -> bool {
        !key.is_empty() && (key == self.token || self.passes.contains(key))
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn lan() -> Subnet {
        Subnet {
            addr: Ipv4Addr::new(192, 168, 0, 10),
            prefix: 24,
        }
    }

    #[test]
    fn subnet_holds_its_own_only() {
        assert!(lan().contains("192.168.0.77".parse().unwrap()));
        assert!(!lan().contains("192.168.1.77".parse().unwrap()));
        assert!(!lan().contains("::1".parse().unwrap()));
    }

    #[test]
    fn codes_are_six_digits() {
        for _ in 0..100 {
            let code = random_code();
            assert_eq!(code.len(), 6);
            assert!(code.bytes().all(|b| b.is_ascii_digit()));
        }
    }

    #[test]
    fn the_right_code_gives_a_pass() {
        let mut access = Access::new(lan());
        let code = access.code.clone();
        let Tried::Pass(pass) = access.try_code("192.168.0.5".parse().unwrap(), &code) else {
            panic!("no pass");
        };
        assert!(access.admits(&pass));
        assert!(access.admits(&access.token.clone()));
        assert!(!access.admits("nothing"));
        assert!(!access.admits(""));
    }

    #[test]
    fn five_wrong_shut_the_address() {
        let mut access = Access::new(lan());
        let from: IpAddr = "192.168.0.5".parse().unwrap();
        let wrong = if access.code == "000000" {
            "000001"
        } else {
            "000000"
        };
        for _ in 0..5 {
            assert_eq!(access.try_code(from, wrong), Tried::Wrong);
        }
        let code = access.code.clone();
        assert_eq!(access.try_code(from, &code), Tried::Shut);
    }

    #[test]
    fn a_hundred_wrong_make_the_code_anew() {
        let mut access = Access::new(lan());
        let old = access.code.clone();
        let wrong = if old == "000000" { "000001" } else { "000000" };
        let mut renewed = false;
        for i in 0..100u32 {
            let from = IpAddr::V4(Ipv4Addr::from(0xC0A8_0000 + i));
            renewed |= access.try_code(from, wrong) == Tried::Renewed;
        }
        assert!(renewed);
    }
}
