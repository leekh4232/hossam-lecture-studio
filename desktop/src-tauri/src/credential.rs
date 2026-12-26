//! One text kept in the system's store of credentials: macOS's Keychain,
//! Windows' Credential Manager. By their functions, as a command (security,
//! cmdkey) would show the secret to other processes in its arguments. Never
//! in a file: without the store, the caller decides what to do.

use std::borrow::Cow;

/// One text's place in the store. The service is the app's own, not shared
/// with the other Hossam apps: a token renewed by one would end the other's.
/// Windows tells the texts apart by the service alone.
pub struct Place {
    pub service: Cow<'static, str>,
    pub account: &'static str,
}

/// The store cannot be used, or refused.
pub struct Unusable;

/// `count` random bytes as hex.
pub fn random_hex(count: usize) -> String {
    let mut bytes = vec![0u8; count];
    getrandom::fill(&mut bytes).expect("the system's random numbers");
    bytes.iter().map(|b| format!("{b:02x}")).collect()
}

#[cfg(target_os = "macos")]
#[cfg_attr(any(test, feature = "test-driver"), allow(dead_code))]
mod system {
    use security_framework::item::{ItemClass, ItemSearchOptions};
    use security_framework::passwords::{
        delete_generic_password, generic_password, set_generic_password_options, PasswordOptions,
    };

    use super::{Place, Unusable};

    const NOT_FOUND: i32 = -25300; // errSecItemNotFound

    /// Without the secret itself, for which macOS may ask the user.
    pub fn exists(place: &Place) -> bool {
        ItemSearchOptions::new()
            .class(ItemClass::generic_password())
            .service(&place.service)
            .account(place.account)
            .search()
            .is_ok()
    }

    pub fn load(place: &Place) -> Option<String> {
        let options = PasswordOptions::new_generic_password(&place.service, place.account);
        String::from_utf8(generic_password(options).ok()?).ok()
    }

    pub fn save(place: &Place, value: &str) -> Result<(), Unusable> {
        // made anew, not changed: the item then trusts the version of the app running now
        let _ = delete(place);
        let mut options = PasswordOptions::new_generic_password(&place.service, place.account);
        options.set_label(crate::docs::APP);
        set_generic_password_options(value.as_bytes(), options).map_err(|_| Unusable)
    }

    pub fn delete(place: &Place) -> Result<(), Unusable> {
        match delete_generic_password(&place.service, place.account) {
            Err(error) if error.code() != NOT_FOUND => Err(Unusable),
            _ => Ok(()),
        }
    }
}

#[cfg(windows)]
#[cfg_attr(any(test, feature = "test-driver"), allow(dead_code))]
mod system {
    use windows::core::{HSTRING, PWSTR};
    use windows::Win32::Foundation::ERROR_NOT_FOUND;
    use windows::Win32::Security::Credentials::{
        CredDeleteW, CredFree, CredReadW, CredWriteW, CREDENTIALW, CRED_PERSIST_LOCAL_MACHINE,
        CRED_TYPE_GENERIC,
    };

    use super::{Place, Unusable};

    pub fn exists(place: &Place) -> bool {
        load(place).is_some()
    }

    pub fn load(place: &Place) -> Option<String> {
        let mut found: *mut CREDENTIALW = std::ptr::null_mut();
        // SAFETY: Windows gives a credential of its own, read before it is freed
        unsafe {
            CredReadW(
                &HSTRING::from(&*place.service),
                CRED_TYPE_GENERIC,
                None,
                &mut found,
            )
            .ok()?;
            let (blob, size) = ((*found).CredentialBlob, (*found).CredentialBlobSize);
            let bytes = if blob.is_null() {
                Vec::new()
            } else {
                std::slice::from_raw_parts(blob, size as usize).to_vec()
            };
            CredFree(found.cast());
            String::from_utf8(bytes).ok()
        }
    }

    pub fn save(place: &Place, value: &str) -> Result<(), Unusable> {
        let wide = |text: &str| -> Vec<u16> { text.encode_utf16().chain([0]).collect() };
        let (mut target, mut user) = (wide(&place.service), wide(place.account));
        let credential = CREDENTIALW {
            Type: CRED_TYPE_GENERIC,
            TargetName: PWSTR(target.as_mut_ptr()),
            UserName: PWSTR(user.as_mut_ptr()),
            CredentialBlobSize: value.len() as u32,
            CredentialBlob: value.as_ptr().cast_mut(),
            // this user on this computer only, not carried to others
            Persist: CRED_PERSIST_LOCAL_MACHINE,
            ..Default::default()
        };
        // SAFETY: what the credential points to outlives the call, which only reads it
        unsafe { CredWriteW(&credential, 0) }.map_err(|_| Unusable)
    }

    pub fn delete(place: &Place) -> Result<(), Unusable> {
        // SAFETY: a name that ends with a zero, as HSTRING has it
        match unsafe { CredDeleteW(&HSTRING::from(&*place.service), CRED_TYPE_GENERIC, None) } {
            Err(error) if error.code() != ERROR_NOT_FOUND.to_hresult() => Err(Unusable),
            _ => Ok(()),
        }
    }
}

/// The tests' store, texts of the thread: never the computer's own.
#[cfg(test)]
pub mod memory {
    use std::cell::{Cell, RefCell};
    use std::collections::HashMap;

    use super::{Place, Unusable};

    thread_local! {
        static KEPT: RefCell<HashMap<String, String>> = RefCell::default();
        pub static REFUSES: Cell<bool> = const { Cell::new(false) };
    }

    pub fn exists(place: &Place) -> bool {
        load(place).is_some()
    }

    pub fn load(place: &Place) -> Option<String> {
        KEPT.with_borrow(|kept| kept.get(&*place.service).cloned())
    }

    pub fn save(place: &Place, value: &str) -> Result<(), Unusable> {
        if REFUSES.get() {
            return Err(Unusable);
        }
        KEPT.with_borrow_mut(|kept| kept.insert(place.service.to_string(), value.into()));
        Ok(())
    }

    pub fn delete(place: &Place) -> Result<(), Unusable> {
        KEPT.with_borrow_mut(|kept| kept.remove(&*place.service));
        Ok(())
    }
}

#[cfg(test)]
pub use memory::{delete, exists, load, save};
/// The store of the automatic run that checks the app: files of made-up
/// secrets in the folder HV_TEST_KEPT, and no store without it.
#[cfg(all(feature = "test-driver", not(test)))]
mod folder {
    use std::path::PathBuf;

    use super::{Place, Unusable};

    fn file(place: &Place) -> Option<PathBuf> {
        Some(PathBuf::from(std::env::var_os("HV_TEST_KEPT")?).join(&*place.service))
    }

    pub fn exists(place: &Place) -> bool {
        load(place).is_some()
    }

    pub fn load(place: &Place) -> Option<String> {
        std::fs::read_to_string(file(place)?).ok()
    }

    pub fn save(place: &Place, value: &str) -> Result<(), Unusable> {
        std::fs::write(file(place).ok_or(Unusable)?, value).map_err(|_| Unusable)
    }

    pub fn delete(place: &Place) -> Result<(), Unusable> {
        let _ = std::fs::remove_file(file(place).ok_or(Unusable)?);
        Ok(())
    }
}

#[cfg(all(feature = "test-driver", not(test)))]
pub use folder::{delete, exists, load, save};
#[cfg(not(any(test, feature = "test-driver")))]
pub use system::{delete, exists, load, save};
