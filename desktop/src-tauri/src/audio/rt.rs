use std::ffi::c_void;
use windows::Win32::System::Threading::{
    GetCurrentThread, SetThreadPriority, THREAD_PRIORITY_TIME_CRITICAL,
};

#[link(name = "kernel32")]
extern "system" {
    fn LoadLibraryA(lp_lib_file_name: *const u8) -> isize;
    fn GetProcAddress(h_module: isize, lp_proc_name: *const u8) -> *const c_void;
}

type AvSetMmThreadCharacteristicsWFn =
    unsafe extern "system" fn(task_name: *const u16, task_index: *mut u32) -> isize;
type AvRevertMmThreadCharacteristicsFn = unsafe extern "system" fn(avrt_handle: isize) -> i32;
type TimeBeginPeriodFn = unsafe extern "system" fn(u_period: u32) -> u32;
type TimeEndPeriodFn = unsafe extern "system" fn(u_period: u32) -> u32;

pub struct RtAudioGuard {
    avrt_handle: isize,
    avrt_revert: Option<AvRevertMmThreadCharacteristicsFn>,
    timer_1ms: bool,
    time_end_period: Option<TimeEndPeriodFn>,
}

impl RtAudioGuard {
    pub fn enter_pro_audio(enable_1ms_timer: bool) -> Self {
        unsafe {
            let _ = SetThreadPriority(GetCurrentThread(), THREAD_PRIORITY_TIME_CRITICAL);

            let mut avrt_handle: isize = 0;
            let mut avrt_revert: Option<AvRevertMmThreadCharacteristicsFn> = None;
            let avrt_mod = LoadLibraryA(b"avrt.dll\0".as_ptr());
            if avrt_mod != 0 {
                let set_ptr =
                    GetProcAddress(avrt_mod, b"AvSetMmThreadCharacteristicsW\0".as_ptr());
                let rev_ptr =
                    GetProcAddress(avrt_mod, b"AvRevertMmThreadCharacteristics\0".as_ptr());
                if !set_ptr.is_null() {
                    let set_fn: AvSetMmThreadCharacteristicsWFn = std::mem::transmute(set_ptr);
                    let task_name: [u16; 10] = [
                        b'P' as u16,
                        b'r' as u16,
                        b'o' as u16,
                        b' ' as u16,
                        b'A' as u16,
                        b'u' as u16,
                        b'd' as u16,
                        b'i' as u16,
                        b'o' as u16,
                        0,
                    ];
                    let mut task_index: u32 = 0;
                    avrt_handle = set_fn(task_name.as_ptr(), &mut task_index);
                }
                if !rev_ptr.is_null() {
                    avrt_revert = Some(std::mem::transmute(rev_ptr));
                }
            }

            let mut timer_1ms = false;
            let mut time_end_period: Option<TimeEndPeriodFn> = None;
            if enable_1ms_timer {
                let winmm_mod = LoadLibraryA(b"winmm.dll\0".as_ptr());
                if winmm_mod != 0 {
                    let begin_ptr = GetProcAddress(winmm_mod, b"timeBeginPeriod\0".as_ptr());
                    let end_ptr = GetProcAddress(winmm_mod, b"timeEndPeriod\0".as_ptr());
                    if !begin_ptr.is_null() && !end_ptr.is_null() {
                        let begin_fn: TimeBeginPeriodFn = std::mem::transmute(begin_ptr);
                        let end_fn: TimeEndPeriodFn = std::mem::transmute(end_ptr);
                        if begin_fn(1) == 0 {
                            timer_1ms = true;
                            time_end_period = Some(end_fn);
                        }
                    }
                }
            }

            Self {
                avrt_handle,
                avrt_revert,
                timer_1ms,
                time_end_period,
            }
        }
    }
}

impl Drop for RtAudioGuard {
    fn drop(&mut self) {
        unsafe {
            if self.avrt_handle != 0 {
                if let Some(revert_fn) = self.avrt_revert {
                    let _ = revert_fn(self.avrt_handle);
                }
                self.avrt_handle = 0;
            }
            if self.timer_1ms {
                if let Some(end_fn) = self.time_end_period {
                    let _ = end_fn(1);
                }
                self.timer_1ms = false;
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::RtAudioGuard;

    #[test]
    fn rt_guard_enters_and_drops_cleanly() {
        let g1 = RtAudioGuard::enter_pro_audio(true);
        drop(g1);
        let g2 = RtAudioGuard::enter_pro_audio(false);
        drop(g2);
    }
}
