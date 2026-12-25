//! One text kept in the system's store of credentials: macOS's Keychain,
//! Windows' Credential Manager. By their functions, as a command (security,
//! cmdkey) would show the secret to other processes in its arguments. Never
//! in a file: without the store, the caller decides what to do.

/// The app's own name in the store, not shared with the other Hossam apps:
/// a token renewed by one would end the other's.
const SERVICE: &str = "kr.hossam.lecturestudio.desktop.feedback";
const ACCOUNT: &str = "github";

/// The store cannot be used, or refused.
pub struct Unusable;

#[cfg(target_os = "macos")]
#[cfg_attr(test, allow(dead_code))]
mod system {
    use security_framework::item::{ItemClass, ItemSearchOptions};
    use security_framework::passwords::{
        delete_generic_password, generic_password, set_generic_password_options, PasswordOptions,
    };

    use super::{Unusable, ACCOUNT, SERVICE};

    const NOT_FOUND: i32 = -25300; // errSecItemNotFound

    /// Without the secret itself, for which macOS may ask the user.
    pub fn exists() -> bool {
        ItemSearchOptions::new()
            .class(ItemClass::generic_password())
            .service(SERVICE)
            .account(ACCOUNT)
            .search()
            .is_ok()
    }

    pub fn load() -> Option<String> {
        let options = PasswordOptions::new_generic_password(SERVICE, ACCOUNT);
        String::from_utf8(generic_password(options).ok()?).ok()
    }

    pub fn save(value: &str) -> Result<(), Unusable> {
        // made anew, not changed: the item then trusts the version of the app running now
        let _ = delete();
        let mut options = PasswordOptions::new_generic_password(SERVICE, ACCOUNT);
        options.set_label(crate::docs::APP);
        set_generic_password_options(value.as_bytes(), options).map_err(|_| Unusable)
    }

    pub fn delete() -> Result<(), Unusable> {
        match delete_generic_password(SERVICE, ACCOUNT) {
            Err(error) if error.code() != NOT_FOUND => Err(Unusable),
            _ => Ok(()),
        }
    }
}

#[cfg(windows)]
#[cfg_attr(test, allow(dead_code))]
mod system {
    use windows::core::{HSTRING, PWSTR};
    use windows::Win32::Foundation::ERROR_NOT_FOUND;
    use windows::Win32::Security::Credentials::{
        CredDeleteW, CredFree, CredReadW, CredWriteW, CREDENTIALW, CRED_PERSIST_LOCAL_MACHINE,
        CRED_TYPE_GENERIC,
    };

    use super::{Unusable, ACCOUNT, SERVICE};

    pub fn exists() -> bool {
        load().is_some()
    }

    pub fn load() -> Option<String> {
        let mut found: *mut CREDENTIALW = std::ptr::null_mut();
        // SAFETY: Windows gives a credential of its own, read before it is freed
        unsafe {
            CredReadW(&HSTRING::from(SERVICE), CRED_TYPE_GENERIC, None, &mut found).ok()?;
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

    pub fn save(value: &str) -> Result<(), Unusable> {
        let wide = |text: &str| -> Vec<u16> { text.encode_utf16().chain([0]).collect() };
        let (mut target, mut user) = (wide(SERVICE), wide(ACCOUNT));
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

    pub fn delete() -> Result<(), Unusable> {
        // SAFETY: a name that ends with a zero, as HSTRING has it
        match unsafe { CredDeleteW(&HSTRING::from(SERVICE), CRED_TYPE_GENERIC, None) } {
            Err(error) if error.code() != ERROR_NOT_FOUND.to_hresult() => Err(Unusable),
            _ => Ok(()),
        }
    }
}

/// The tests' store, a text of the thread: never the computer's own.
#[cfg(test)]
pub mod memory {
    use std::cell::{Cell, RefCell};

    use super::Unusable;

    thread_local! {
        static KEPT: RefCell<Option<String>> = const { RefCell::new(None) };
        pub static REFUSES: Cell<bool> = const { Cell::new(false) };
    }

    pub fn exists() -> bool {
        load().is_some()
    }

    pub fn load() -> Option<String> {
        KEPT.with_borrow(|kept| kept.clone())
    }

    pub fn save(value: &str) -> Result<(), Unusable> {
        if REFUSES.get() {
            return Err(Unusable);
        }
        KEPT.replace(Some(value.into()));
        Ok(())
    }

    pub fn delete() -> Result<(), Unusable> {
        KEPT.replace(None);
        Ok(())
    }
}

#[cfg(test)]
pub use memory::{delete, exists, load, save};
#[cfg(not(test))]
pub use system::{delete, exists, load, save};
