//! Small Android-facing C ABI around EVN-Native's existing .rez and QuickDraw decoder.
//! The JNI bridge passes paths; this library writes one bounded PNG preview.
use evfiles::{OsType, graphics, rez};
use std::ffi::CStr;
use std::os::raw::c_char;
use std::panic::{AssertUnwindSafe, catch_unwind};
use std::fs;

#[unsafe(no_mangle)]
pub extern "C" fn evn_plugin_artwork(input: *const c_char, output: *const c_char) -> i32 {
    if input.is_null() || output.is_null() { return 1; }
    let result = catch_unwind(AssertUnwindSafe(|| {
        let input = unsafe { CStr::from_ptr(input) }.to_str().map_err(|_| ())?;
        let output = unsafe { CStr::from_ptr(output) }.to_str().map_err(|_| ())?;
        let bytes = fs::read(input).map_err(|_| ())?;
        let resources = rez::read_repairing(&bytes).map_err(|_| ())?.0;
        let pict = OsType::parse("PICT").ok_or(())?;
        let mut best: Option<(u128, Vec<u8>)> = None;

        // Largest candidate resource first; bound work on malformed or unusually large archives.
        let mut candidates: Vec<_> = resources.resources.iter()
            .filter(|r| r.kind == pict && r.data.len() >= 512 && r.data.len() <= 8 * 1024 * 1024)
            .collect();
        candidates.sort_by_key(|r| std::cmp::Reverse(r.data.len()));
        candidates.truncate(160);

        for resource in candidates {
            let Ok(image) = graphics::pict(&resource.data) else { continue };
            if image.width < 180 || image.height < 120 || image.width > 4096 || image.height > 4096 {
                continue;
            }
            if image.colours(8) < 4 { continue; }
            let ratio = image.width as f64 / image.height as f64;
            if !(0.62..=2.8).contains(&ratio) { continue; }
            let area = (image.width as u128) * (image.height as u128);
            let ratio_bonus = if (1.15..=2.05).contains(&ratio) { 1_000_000 } else { 0 };
            let score = area.saturating_add(ratio_bonus);
            if best.as_ref().is_none_or(|(old, _)| score > *old) {
                best = Some((score, image.fit(1200).png()));
            }
        }
        let Some((_, png)) = best else { return Err(()) };
        fs::write(output, png).map_err(|_| ())?;
        Ok::<(), ()>(())
    }));
    match result { Ok(Ok(())) => 0, _ => 2 }
}
