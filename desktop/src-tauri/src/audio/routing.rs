use super::devices::ensure_com;
use std::collections::HashSet;
use std::ffi::c_void;
use std::ptr;
use windows::core::{GUID, HSTRING, PWSTR};
use windows::Win32::Foundation::CloseHandle;
use windows::Win32::UI::Shell::PropertiesSystem::PROPERTYKEY;
use windows::Win32::Media::Audio::{IMMDeviceEnumerator, MMDeviceEnumerator};
use windows::Win32::System::Com::StructuredStorage::PropVariantToStringAlloc;
use windows::Win32::System::Com::{CoCreateInstance, CoTaskMemFree, CLSCTX_ALL, STGM_READ};
use windows::Win32::System::Diagnostics::ToolHelp::{
    CreateToolhelp32Snapshot, Process32FirstW, Process32NextW, PROCESSENTRY32W, TH32CS_SNAPPROCESS,
};

const POLICY_CLASS_NAME: &str = "Windows.Media.Internal.AudioPolicyConfig";
const DEVINTERFACE_AUDIO_RENDER: &str = "{e6327cad-dcec-4949-ae8a-991e976a79d2}";
const DEFAULT_ENDPOINT_SUBKEY: &str = r"Software\Microsoft\Multimedia\Audio\DefaultEndpoint";

const IID_POLICY_21H2: GUID = GUID::from_u128(0xab3d4648_e242_459f_b02f_541c70306324);
const IID_POLICY_1803: GUID = GUID::from_u128(0x2a59116d_6c4f_45e0_a74f_707e3fef9258);

const PKEY_ENDPOINT_CONTAINER_ID: PROPERTYKEY = PROPERTYKEY {
    fmtid: GUID::from_u128(0x9637b4b9_11ee_4c35_b43c_7b2452c993cc),
    pid: 1,
};

const HKEY_CURRENT_USER: isize = -2147483647; // 0x80000001u32 as i32 as isize
const KEY_READ: u32 = 0x20019;
const KEY_SET_VALUE: u32 = 0x0002;
const REG_SZ: u32 = 1;
const ERROR_SUCCESS: i32 = 0;

#[link(name = "kernel32")]
extern "system" {
    fn LoadLibraryW(lp_lib_file_name: *const u16) -> *mut c_void;
    fn GetProcAddress(h_module: *mut c_void, lp_proc_name: *const i8) -> *mut c_void;
}

#[link(name = "advapi32")]
extern "system" {
    fn RegOpenKeyExW(
        hkey: isize,
        lp_sub_key: *const u16,
        ul_options: u32,
        sam_desired: u32,
        phk_result: *mut isize,
    ) -> i32;
    fn RegEnumKeyExW(
        hkey: isize,
        dw_index: u32,
        lp_name: *mut u16,
        lpcch_name: *mut u32,
        lp_reserved: *mut u32,
        lp_class: *mut u16,
        lpcch_class: *mut u32,
        lpft_last_write_time: *mut c_void,
    ) -> i32;
    fn RegQueryValueExW(
        hkey: isize,
        lp_value_name: *const u16,
        lp_reserved: *mut u32,
        lp_type: *mut u32,
        lp_data: *mut u8,
        lpcb_data: *mut u32,
    ) -> i32;
    fn RegSetValueExW(
        hkey: isize,
        lp_value_name: *const u16,
        reserved: u32,
        dw_type: u32,
        lp_data: *const u8,
        cb_data: u32,
    ) -> i32;
    fn RegDeleteValueW(hkey: isize, lp_value_name: *const u16) -> i32;
    fn RegCloseKey(hkey: isize) -> i32;
}

type FnRoInitialize = unsafe extern "system" fn(i32) -> i32;
type FnRoGetActivationFactory =
    unsafe extern "system" fn(*mut c_void, *const GUID, *mut *mut c_void) -> i32;
type FnWindowsCreateString = unsafe extern "system" fn(*const u16, u32, *mut *mut c_void) -> i32;
type FnWindowsDeleteString = unsafe extern "system" fn(*mut c_void) -> i32;
type FnWindowsGetStringRawBuffer = unsafe extern "system" fn(*mut c_void, *mut u32) -> *const u16;

type FnRelease = unsafe extern "system" fn(*mut c_void) -> u32;
type FnSetPersistedDefaultAudioEndpoint =
    unsafe extern "system" fn(*mut c_void, u32, i32, i32, *mut c_void) -> i32;
type FnGetPersistedDefaultAudioEndpoint =
    unsafe extern "system" fn(*mut c_void, u32, i32, i32, *mut *mut c_void) -> i32;

struct CombaseApi {
    ro_initialize: FnRoInitialize,
    ro_get_activation_factory: FnRoGetActivationFactory,
    windows_create_string: FnWindowsCreateString,
    windows_delete_string: FnWindowsDeleteString,
    windows_get_string_raw_buffer: FnWindowsGetStringRawBuffer,
}

fn to_wide_null(s: &str) -> Vec<u16> {
    s.encode_utf16().chain(std::iter::once(0)).collect()
}

fn load_combase() -> Option<CombaseApi> {
    unsafe {
        let lib_name = to_wide_null("combase.dll");
        let hmod = LoadLibraryW(lib_name.as_ptr());
        if hmod.is_null() {
            return None;
        }
        let get = |sym: &[u8]| -> Option<*mut c_void> {
            let p = GetProcAddress(hmod, sym.as_ptr() as *const i8);
            (!p.is_null()).then_some(p)
        };
        Some(CombaseApi {
            ro_initialize: std::mem::transmute(get(b"RoInitialize\0")?),
            ro_get_activation_factory: std::mem::transmute(get(b"RoGetActivationFactory\0")?),
            windows_create_string: std::mem::transmute(get(b"WindowsCreateString\0")?),
            windows_delete_string: std::mem::transmute(get(b"WindowsDeleteString\0")?),
            windows_get_string_raw_buffer: std::mem::transmute(get(b"WindowsGetStringRawBuffer\0")?),
        })
    }
}

struct PolicyFactory {
    combase: CombaseApi,
    ptr: *mut c_void,
    set_slot: usize,
    get_slot: usize,
}

impl PolicyFactory {
    fn acquire() -> Option<Self> {
        let combase = load_combase()?;
        unsafe {
            // RO_INIT_MULTITHREADED = 1; ignore S_FALSE / RPC_E_CHANGED_MODE if already initialized
            let _ = (combase.ro_initialize)(1);
            let cls_utf16: Vec<u16> = POLICY_CLASS_NAME.encode_utf16().collect();
            let mut hstr: *mut c_void = ptr::null_mut();
            let hr = (combase.windows_create_string)(
                cls_utf16.as_ptr(),
                cls_utf16.len() as u32,
                &mut hstr,
            );
            if hr < 0 || hstr.is_null() {
                return None;
            }

            let mut factory_ptr: *mut c_void = ptr::null_mut();
            let hr_21h2 =
                (combase.ro_get_activation_factory)(hstr, &IID_POLICY_21H2, &mut factory_ptr);
            let (set_slot, get_slot) = if hr_21h2 >= 0 && !factory_ptr.is_null() {
                (25, 26)
            } else {
                factory_ptr = ptr::null_mut();
                let hr_1803 =
                    (combase.ro_get_activation_factory)(hstr, &IID_POLICY_1803, &mut factory_ptr);
                if hr_1803 >= 0 && !factory_ptr.is_null() {
                    (23, 24)
                } else {
                    let _ = (combase.windows_delete_string)(hstr);
                    return None;
                }
            };

            let _ = (combase.windows_delete_string)(hstr);
            Some(Self {
                combase,
                ptr: factory_ptr,
                set_slot,
                get_slot,
            })
        }
    }

    fn get_persisted(&self, pid: u32, flow: i32, role: i32) -> Option<String> {
        unsafe {
            let vtbl = *(self.ptr as *const *const *mut c_void);
            let fn_ptr = *vtbl.add(self.get_slot);
            let get_fn: FnGetPersistedDefaultAudioEndpoint = std::mem::transmute(fn_ptr);
            let mut hstr_out: *mut c_void = ptr::null_mut();
            let hr = get_fn(self.ptr, pid, flow, role, &mut hstr_out);
            if hr < 0 || hstr_out.is_null() {
                return None;
            }
            let mut len: u32 = 0;
            let buf = (self.combase.windows_get_string_raw_buffer)(hstr_out, &mut len);
            let s = if !buf.is_null() && len > 0 {
                let slice = std::slice::from_raw_parts(buf, len as usize);
                Some(String::from_utf16_lossy(slice))
            } else {
                None
            };
            let _ = (self.combase.windows_delete_string)(hstr_out);
            s
        }
    }

    fn set_persisted(&self, pid: u32, flow: i32, role: i32, device_hstr: *mut c_void) -> i32 {
        unsafe {
            let vtbl = *(self.ptr as *const *const *mut c_void);
            let fn_ptr = *vtbl.add(self.set_slot);
            let set_fn: FnSetPersistedDefaultAudioEndpoint = std::mem::transmute(fn_ptr);
            set_fn(self.ptr, pid, flow, role, device_hstr)
        }
    }

    fn create_hstring(&self, s: &str) -> *mut c_void {
        unsafe {
            let utf16: Vec<u16> = s.encode_utf16().collect();
            let mut out: *mut c_void = ptr::null_mut();
            let hr = (self.combase.windows_create_string)(utf16.as_ptr(), utf16.len() as u32, &mut out);
            if hr >= 0 {
                out
            } else {
                ptr::null_mut()
            }
        }
    }

    fn delete_hstring(&self, hstr: *mut c_void) {
        if !hstr.is_null() {
            unsafe {
                let _ = (self.combase.windows_delete_string)(hstr);
            }
        }
    }
}

impl Drop for PolicyFactory {
    fn drop(&mut self) {
        if !self.ptr.is_null() {
            unsafe {
                let vtbl = *(self.ptr as *const *const *mut c_void);
                let release_ptr = *vtbl.add(2);
                let release_fn: FnRelease = std::mem::transmute(release_ptr);
                let _ = release_fn(self.ptr);
            }
            self.ptr = ptr::null_mut();
        }
    }
}

pub fn to_policy_device_id(mmdev_id: &str) -> String {
    format!(
        r"\\?\SWD#MMDEVAPI#{}#{}",
        mmdev_id.trim(),
        DEVINTERFACE_AUDIO_RENDER
    )
}

pub fn parse_mmdev_id_from_policy(policy_str: &str) -> Option<String> {
    let lower = policy_str.to_lowercase();
    let needle = "swd#mmdevapi#";
    let start = lower.find(needle)? + needle.len();
    let rest = &policy_str[start..];
    let end = rest.find('#').unwrap_or(rest.len());
    let trimmed = rest[..end].trim();
    if trimmed.is_empty() {
        None
    } else {
        Some(trimmed.to_string())
    }
}

pub fn friendly_app_name(raw_name: &str) -> String {
    let trimmed = raw_name.trim();
    if trimmed.is_empty() {
        return "Unknown App".to_string();
    }
    let lower = trimmed.to_lowercase();
    if lower.contains("zunemusic") {
        return "Media Player".to_string();
    }
    let exe = trimmed.rsplit('\\').next().unwrap_or(trimmed);
    match exe.to_lowercase().as_str() {
        "chrome.exe" => "Google Chrome".to_string(),
        "msedge.exe" => "Microsoft Edge".to_string(),
        "firefox.exe" => "Mozilla Firefox".to_string(),
        "brave.exe" => "Brave".to_string(),
        "opera.exe" => "Opera".to_string(),
        "discord.exe" => "Discord".to_string(),
        "discordcanary.exe" => "Discord Canary".to_string(),
        "teamspeak.exe" => "TeamSpeak".to_string(),
        "valorant-win64-shipping.exe" => "VALORANT".to_string(),
        "cs2.exe" => "Counter-Strike 2".to_string(),
        "fortniteclient-win64-shipping.exe" => "Fortnite".to_string(),
        "resolve.exe" => "DaVinci Resolve".to_string(),
        "spotify.exe" => "Spotify".to_string(),
        "obs64.exe" => "OBS Studio".to_string(),
        "rocketleague.exe" => "Rocket League".to_string(),
        "photoshop.exe" => "Adobe Photoshop".to_string(),
        "antigravity.exe" => "Antigravity".to_string(),
        "mpc-hc64.exe" => "MPC-HC".to_string(),
        "assettocorsa.exe" => "Assetto Corsa".to_string(),
        "robloxplayerbeta.exe" => "Roblox".to_string(),
        _ => {
            let base = if let Some((_, after_bang)) = exe.split_once('!') {
                after_bang.rsplit('.').next().unwrap_or(after_bang)
            } else {
                exe
            };
            let clean = base
                .strip_suffix(".exe")
                .or_else(|| base.strip_suffix(".EXE"))
                .unwrap_or(base);
            let mut chars = clean.chars();
            match chars.next() {
                Some(first) => format!("{}{}", first.to_ascii_uppercase(), chars.as_str()),
                None => clean.to_string(),
            }
        }
    }
}

pub struct PersistedAppEntry {
    pub registry_key: String,
    pub app_path: String,
    pub process_name: String,
    pub display_name: String,
    pub routed_device_id: Option<String>,
}

fn reg_query_string(hkey: isize, value_name: Option<&str>) -> Option<String> {
    unsafe {
        let name_w = value_name.map(to_wide_null);
        let name_ptr = name_w.as_ref().map(|v| v.as_ptr()).unwrap_or(ptr::null());
        let mut reg_type: u32 = 0;
        let mut byte_len: u32 = 0;
        let res = RegQueryValueExW(
            hkey,
            name_ptr,
            ptr::null_mut(),
            &mut reg_type,
            ptr::null_mut(),
            &mut byte_len,
        );
        if res != ERROR_SUCCESS || reg_type != REG_SZ || byte_len == 0 {
            return None;
        }
        let u16_len = (byte_len as usize + 1) / 2;
        let mut buf = vec![0u16; u16_len];
        let res2 = RegQueryValueExW(
            hkey,
            name_ptr,
            ptr::null_mut(),
            &mut reg_type,
            buf.as_mut_ptr() as *mut u8,
            &mut byte_len,
        );
        if res2 != ERROR_SUCCESS {
            return None;
        }
        while buf.last() == Some(&0) {
            buf.pop();
        }
        let s = String::from_utf16_lossy(&buf);
        let trimmed = s.trim();
        (!trimmed.is_empty()).then(|| trimmed.to_string())
    }
}

fn reg_set_string(hkey: isize, value_name: &str, value: &str) -> bool {
    unsafe {
        let name_w = to_wide_null(value_name);
        let val_w = to_wide_null(value);
        let bytes = (val_w.len() * 2) as u32;
        RegSetValueExW(
            hkey,
            name_w.as_ptr(),
            0,
            REG_SZ,
            val_w.as_ptr() as *const u8,
            bytes,
        ) == ERROR_SUCCESS
    }
}

fn reg_delete_value(hkey: isize, value_name: &str) -> bool {
    unsafe {
        let name_w = to_wide_null(value_name);
        let rc = RegDeleteValueW(hkey, name_w.as_ptr());
        // ERROR_FILE_NOT_FOUND (2) means already absent/default
        rc == ERROR_SUCCESS || rc == 2
    }
}

pub fn list_persisted_audio_apps() -> Vec<PersistedAppEntry> {
    let mut entries = Vec::new();
    unsafe {
        let base_w = to_wide_null(DEFAULT_ENDPOINT_SUBKEY);
        let mut root_key: isize = 0;
        if RegOpenKeyExW(HKEY_CURRENT_USER, base_w.as_ptr(), 0, KEY_READ, &mut root_key)
            != ERROR_SUCCESS
        {
            return entries;
        }

        let mut index: u32 = 0;
        let mut name_buf = [0u16; 512];
        loop {
            let mut name_len = name_buf.len() as u32;
            let rc = RegEnumKeyExW(
                root_key,
                index,
                name_buf.as_mut_ptr(),
                &mut name_len,
                ptr::null_mut(),
                ptr::null_mut(),
                ptr::null_mut(),
                ptr::null_mut(),
            );
            if rc != ERROR_SUCCESS {
                break;
            }
            index += 1;

            let subkey_name = String::from_utf16_lossy(&name_buf[..name_len as usize]);
            if subkey_name.trim().is_empty() {
                continue;
            }

            let sub_w = to_wide_null(&subkey_name);
            let mut sub_hkey: isize = 0;
            if RegOpenKeyExW(root_key, sub_w.as_ptr(), 0, KEY_READ, &mut sub_hkey) != ERROR_SUCCESS
            {
                continue;
            }

            if let Some(app_path) = reg_query_string(sub_hkey, None) {
                let proc_name = app_path.rsplit('\\').next().unwrap_or(&app_path).to_string();
                let proc_lower = proc_name.to_lowercase();
                if !proc_lower.is_empty() && proc_lower != "soundflow.exe" {
                    let policy_val = reg_query_string(sub_hkey, Some("000_000"))
                        .or_else(|| reg_query_string(sub_hkey, Some("001_000")));
                    let routed_device_id =
                        policy_val.as_deref().and_then(parse_mmdev_id_from_policy);
                    let display_name = friendly_app_name(&proc_name);
                    entries.push(PersistedAppEntry {
                        registry_key: subkey_name,
                        app_path,
                        process_name: proc_name,
                        display_name,
                        routed_device_id,
                    });
                }
            }

            let _ = RegCloseKey(sub_hkey);
        }

        let _ = RegCloseKey(root_key);
    }
    entries
}

pub fn get_persisted_device_for_pid(pid: u32) -> Option<String> {
    if pid == 0 || pid == std::process::id() {
        return None;
    }
    let factory = PolicyFactory::acquire()?;
    let raw = factory
        .get_persisted(pid, 0, 0)
        .or_else(|| factory.get_persisted(pid, 0, 1))?;
    parse_mmdev_id_from_policy(&raw)
}

pub fn snapshot_all_running_pids() -> std::collections::HashMap<String, Vec<u32>> {
    let self_pid = std::process::id();
    let mut map: std::collections::HashMap<String, Vec<u32>> = std::collections::HashMap::new();
    unsafe {
        let Ok(snap) = CreateToolhelp32Snapshot(TH32CS_SNAPPROCESS, 0) else {
            return map;
        };
        let mut entry = PROCESSENTRY32W::default();
        entry.dwSize = std::mem::size_of::<PROCESSENTRY32W>() as u32;
        if Process32FirstW(snap, &mut entry).is_ok() {
            loop {
                if entry.th32ProcessID != 0 && entry.th32ProcessID != self_pid {
                    let len = entry
                        .szExeFile
                        .iter()
                        .position(|&c| c == 0)
                        .unwrap_or(entry.szExeFile.len());
                    let exe = String::from_utf16_lossy(&entry.szExeFile[..len]).to_lowercase();
                    if !exe.is_empty() {
                        map.entry(exe).or_default().push(entry.th32ProcessID);
                    }
                }
                if Process32NextW(snap, &mut entry).is_err() {
                    break;
                }
            }
        }
        let _ = CloseHandle(snap);
    }
    map
}

pub fn find_running_pids_by_exe(process_name: &str) -> Vec<u32> {
    let target = process_name.trim().to_lowercase();
    if target.is_empty() {
        return Vec::new();
    }
    let self_pid = std::process::id();
    let mut pids = Vec::new();
    unsafe {
        let Ok(snap) = CreateToolhelp32Snapshot(TH32CS_SNAPPROCESS, 0) else {
            return pids;
        };
        let mut entry = PROCESSENTRY32W::default();
        entry.dwSize = std::mem::size_of::<PROCESSENTRY32W>() as u32;
        if Process32FirstW(snap, &mut entry).is_ok() {
            loop {
                let len = entry
                    .szExeFile
                    .iter()
                    .position(|&c| c == 0)
                    .unwrap_or(entry.szExeFile.len());
                let exe = String::from_utf16_lossy(&entry.szExeFile[..len]);
                if exe.to_lowercase() == target
                    && entry.th32ProcessID != 0
                    && entry.th32ProcessID != self_pid
                {
                    pids.push(entry.th32ProcessID);
                }
                if Process32NextW(snap, &mut entry).is_err() {
                    break;
                }
            }
        }
        let _ = CloseHandle(snap);
    }
    pids
}

fn get_device_container_guid(mmdev_id: &str) -> Option<String> {
    ensure_com();
    unsafe {
        let enumerator: IMMDeviceEnumerator =
            CoCreateInstance(&MMDeviceEnumerator, None, CLSCTX_ALL).ok()?;
        let h_id = HSTRING::from(mmdev_id);
        let device = enumerator.GetDevice(&h_id).ok()?;
        let props = device.OpenPropertyStore(STGM_READ).ok()?;
        let var = props.GetValue(&PKEY_ENDPOINT_CONTAINER_ID).ok()?;
        let pwstr: PWSTR = PropVariantToStringAlloc(&var).ok()?;
        let s = pwstr.to_string().ok();
        CoTaskMemFree(Some(pwstr.0 as *const _));
        s.and_then(|val| {
            let t = val.trim().to_string();
            (!t.is_empty()).then_some(t)
        })
    }
}

pub fn set_app_windows_audio_output(
    pid: Option<u32>,
    process_name: Option<&str>,
    registry_key: Option<&str>,
    target_device_id: Option<&str>,
) -> Result<(), String> {
    let self_pid = std::process::id();
    let mut candidate_pids: Vec<u32> = Vec::new();
    let mut seen: HashSet<u32> = HashSet::new();

    if let Some(p) = pid {
        if p != 0 && p != self_pid && seen.insert(p) {
            candidate_pids.push(p);
        }
    }
    if let Some(exe) = process_name {
        for p in find_running_pids_by_exe(exe) {
            if p != 0 && p != self_pid && seen.insert(p) {
                candidate_pids.push(p);
            }
        }
    }

    let policy_str = target_device_id
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(to_policy_device_id);

    let mut any_com_ok = false;
    if !candidate_pids.is_empty() {
        if let Some(factory) = PolicyFactory::acquire() {
            let hstr = match policy_str.as_deref() {
                Some(s) => factory.create_hstring(s),
                None => ptr::null_mut(),
            };
            let valid_hstr = policy_str.is_none() || !hstr.is_null();
            if valid_hstr {
                for p in &candidate_pids {
                    let hr_console = factory.set_persisted(*p, 0, 0, hstr);
                    let hr_media = factory.set_persisted(*p, 0, 1, hstr);
                    let hr_comm = factory.set_persisted(*p, 0, 2, hstr);
                    if hr_console >= 0 || hr_media >= 0 || hr_comm >= 0 {
                        any_com_ok = true;
                    }
                }
            }
            factory.delete_hstring(hstr);
        }
    }

    let mut reg_ok = false;
    if !any_com_ok {
        if let Some(subkey) = registry_key.map(str::trim).filter(|s| !s.is_empty()) {
            let full_subkey = format!(r"{}\{}", DEFAULT_ENDPOINT_SUBKEY, subkey);
            let sub_w = to_wide_null(&full_subkey);
            unsafe {
                let mut hkey: isize = 0;
                if RegOpenKeyExW(
                    HKEY_CURRENT_USER,
                    sub_w.as_ptr(),
                    0,
                    KEY_SET_VALUE,
                    &mut hkey,
                ) == ERROR_SUCCESS
                {
                    if let (Some(dev_id), Some(pstr)) = (
                        target_device_id.map(str::trim).filter(|s| !s.is_empty()),
                        policy_str.as_deref(),
                    ) {
                        let ok0 = reg_set_string(hkey, "000_000", pstr);
                        let ok1 = reg_set_string(hkey, "001_000", pstr);
                        let ok2 = reg_set_string(hkey, "002_000", pstr);
                        if let Some(guid) = get_device_container_guid(dev_id) {
                            let _ = reg_set_string(hkey, "000_000_p", &guid);
                            let _ = reg_set_string(hkey, "001_000_p", &guid);
                            let _ = reg_set_string(hkey, "002_000_p", &guid);
                        }
                        reg_ok = ok0 || ok1 || ok2;
                    } else {
                        let d0 = reg_delete_value(hkey, "000_000");
                        let d1 = reg_delete_value(hkey, "001_000");
                        let d2 = reg_delete_value(hkey, "002_000");
                        let d0p = reg_delete_value(hkey, "000_000_p");
                        let d1p = reg_delete_value(hkey, "001_000_p");
                        let d2p = reg_delete_value(hkey, "002_000_p");
                        reg_ok = d0 && d1 && d2 && d0p && d1p && d2p;
                    }
                    let _ = RegCloseKey(hkey);
                }
            }
        }
    }

    if any_com_ok || reg_ok {
        Ok(())
    } else {
        Err("Could not update Windows audio routing for this app".to_string())
    }
}

const RUN_SUBKEY: &str = r"Software\Microsoft\Windows\CurrentVersion\Run";
const STARTUP_VALUE_NAME: &str = "SoundFlow";

pub fn get_windows_startup_enabled() -> bool {
    unsafe {
        let sub_w = to_wide_null(RUN_SUBKEY);
        let mut hkey: isize = 0;
        if RegOpenKeyExW(HKEY_CURRENT_USER, sub_w.as_ptr(), 0, KEY_READ, &mut hkey) != ERROR_SUCCESS
        {
            return false;
        }
        let exists = reg_query_string(hkey, Some(STARTUP_VALUE_NAME)).is_some();
        let _ = RegCloseKey(hkey);
        exists
    }
}

pub fn set_windows_startup_enabled(enabled: bool) -> Result<bool, String> {
    unsafe {
        let sub_w = to_wide_null(RUN_SUBKEY);
        let mut hkey: isize = 0;
        if RegOpenKeyExW(
            HKEY_CURRENT_USER,
            sub_w.as_ptr(),
            0,
            KEY_SET_VALUE,
            &mut hkey,
        ) != ERROR_SUCCESS
        {
            return Err("Failed to open Windows Run registry key".to_string());
        }
        let ok = if enabled {
            match std::env::current_exe() {
                Ok(exe) => {
                    let quoted = format!("\"{}\"", exe.to_string_lossy());
                    reg_set_string(hkey, STARTUP_VALUE_NAME, &quoted)
                }
                Err(_) => false,
            }
        } else {
            reg_delete_value(hkey, STARTUP_VALUE_NAME)
        };
        let _ = RegCloseKey(hkey);
        if ok {
            Ok(enabled)
        } else {
            Err("Failed to update Windows startup setting".to_string())
        }
    }
}

#[cfg(test)]
mod tests {
    use super::{friendly_app_name, parse_mmdev_id_from_policy, to_policy_device_id};

    #[test]
    fn policy_device_id_round_trips() {
        let mmdev = "{0.0.0.00000000}.{2610aaec-64b5-4aff-a75d-2125ad48f3a3}";
        let policy = to_policy_device_id(mmdev);
        assert_eq!(
            policy,
            r"\\?\SWD#MMDEVAPI#{0.0.0.00000000}.{2610aaec-64b5-4aff-a75d-2125ad48f3a3}#{e6327cad-dcec-4949-ae8a-991e976a79d2}"
        );
        assert_eq!(
            parse_mmdev_id_from_policy(&policy),
            Some(mmdev.to_string())
        );
        assert_eq!(
            parse_mmdev_id_from_policy(&policy.to_lowercase()),
            Some(mmdev.to_string())
        );
        assert_eq!(parse_mmdev_id_from_policy("invalid"), None);
    }

    #[test]
    fn friendly_app_name_formats_known_and_unknown() {
        assert_eq!(friendly_app_name("chrome.exe"), "Google Chrome");
        assert_eq!(friendly_app_name("Resolve.exe"), "DaVinci Resolve");
        assert_eq!(
            friendly_app_name(r"\Device\HarddiskVolume4\Riot Games\VALORANT-Win64-Shipping.exe"),
            "VALORANT"
        );
        assert_eq!(friendly_app_name("cs2.exe"), "Counter-Strike 2");
        assert_eq!(
            friendly_app_name("Microsoft.ZuneMusic_8wekyb3d8bbwe!Microsoft.ZuneMusic"),
            "Media Player"
        );
        assert_eq!(friendly_app_name("customapp.exe"), "Customapp");
    }
}
