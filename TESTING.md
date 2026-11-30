# Emulator test log (MapLedger v0.1)

## Environment
- Toolchain: /workspace/tools (setup.sh re-creates JDK 21 + SDK; env.sh exports paths). shot helper: /workspace/tools/shot.sh
- AVD ml34: API 34 google_apis x86_64 (has libndk_translation → runs Amap's ARM-only native libs), 720x1600@320dpi.
- KVM: /dev/kvm chmod 666 + vmx present, but vCPU creation oopses in host kernel (`kvm_spurious_fault` in
  kvm_arch_vcpu_create, dmesg) → KVM unusable on this box. MTTCG (`-accel tcg,thread=multi`) boots but netd/zygote
  crash-loop forever. Working config: single-thread TCG, 2 cores, `-prop ro.hw_timeout_multiplier=20`,
  heavy Google packages disabled (gms, vending, gboard, launcher, bluetooth…).
- `adb exec-out screencap` returns black frames for app windows on this setup; use
  `adb emu screenrecord screenshot` (shot.sh) instead.

## Bugs found & fixed
1. Nearby sheet + locate button never appeared: SheetState.anchors was a plain var, offset lambda did not observe it.
   → anchors is now snapshot state. (verified after fix: pending)
2. setPointToCenter could be lost if map controller wasn't ready → anchor stored and applied when controller ready.
3. R8 release: missing com.amap.ams.gnss.* → keep/dontwarn rules.

## Results
(see below, appended as tests run)
4. Nearby list stuck on "正在查找…" forever when the POI request timed out: TimeoutCancellationException is a
   CancellationException and was re-thrown → state never left loading. → handled as an error now (shows retry).
5. Map view creation deferred until after the first frame (heavy native init off the first frame).
6. If location resolved before the deferred map existed, camera stayed at the fallback city → animate when controller ready.

### Run 3 (04:57 UTC)
- Privacy consent screen → 同意 → system location dialog → "While using the app": PASS
- Amap location (mock geo fix 31.2304,121.4737 → GCJ-02 31.22847,121.47822): PASS
- Amap PoiSearch around location: code=1000, 25 POIs (first call ~20 s on TCG emulator, then ~8 s): PASS (key auth OK)

## Run 4 (05:00–05:09 UTC) — debug build from Run 3
- PASS Amap tiles render fully (roads, buildings, POI labels) ~1 min after first launch under TCG.
- PASS tap POI -> amount sheet, auto category 餐饮 from 西餐厅 typecode; keypad 128.5 -> DB 12850 cents.
- PASS 完成 -> sheet closes, month total rolls to ¥128.50, category pin appears, "来过 1 次" badge.
- PASS category override (诚物玩味 购物->娱乐) remembered on reopen; invalid second '.' rejected.
- PASS map drag -> camera idle user=true -> new POI search (25).
- PASS 就记在图钉这里 -> custom place sheet; saved as 生活.
- PASS ledger (totals, category bar, legend, day group), row -> place detail, pin tap -> place detail,
  在地图上看 -> camera to place, 再记一笔 -> amount sheet, back stack sheet->detail->map.
- No FATAL/ANR/auth errors in logcat.
Bugs found -> fixed in code (Run 5 rebuild):
 7. Reverse geocode never called back within 8s -> 12s timeout + log + fallback name "<nearest POI>附近".
 8. Hint said "根据…自动分类" for remembered category when opened from detail -> use hasOverride().
 9. Hint after reopen said "已改为…" -> compare against initialCategory.
10. Category chip row scrolled even when chip visible -> only scroll if index>=3.
11. Ledger pins tiny vs Amap icons -> 22/26/30dp with white ¥ glyph.
12. Legend percent truncation (73/19/6) -> rounding; amount/name spacing; detail rows no longer repeat place name.
13. "0m" -> "就在这"; soft top gradient for status-bar legibility over the map.

## Run 5 (13:23–13:32 Asia/Shanghai on device; box logs UTC) — debug build 05:20 UTC
Tooling: emulator-side grab (`adb emu screenrecord screenshot`) and the image viewer cache were giving
stale frames; tools/shot.sh now uses guest `adb exec-out screencap -p` (live) and a unique view copy.
- PASS cold start: first POI search 22.6s, within new 25s timeout (+1 auto retry) — no error row.
- PASS fix 7: custom pin named "西藏南路附近" (regeo code=1000).
- PASS fix 9/8: reopen remembered place -> "按你上次在这里的选择：娱乐".
- PASS fix 11: ¥ badge pins visible; fix 12: legend 61%/39% sums to 100, amount spacing ok.
- PASS keypad: "." then "00" -> 0.00, 完成 disabled at 0; 58 saved -> toast "已记录 ¥58.00 · 餐饮", total 307.50.
- PASS swipe-delete (red reveal + trash), DB row removed, totals update.
Bugs -> fixed (Run 6 build):
14. Saved toast overlapped the month pill -> moved below the top bar.
15. Delete had no undo -> "已删除 … 撤销" pill (6s).
- PASS dark mode (Run 5b, build 05:35 UTC): `cmd uimode night yes` switches live without relaunch; night map,
  dark sheet/keypad/ledger. Bug 16 found: status-bar icons stayed dark on dark -> fixed (WindowCompat
  insets controller synced to theme in MapLedgerTheme); verified white icons after rebuild.
- PASS rotation: activity is portrait-locked; forcing user_rotation=1 keeps ROTATION_0 and the open amount
  sheet (¥25) intact.
- Process death (kill -9 while backgrounded, relaunch from task): no crash, ledger/overrides intact, but
  Bug 17: camera/list restored at the fallback city because `located` was saved and `center` wasn't ->
  fixed: center is rememberSaveable and the app re-locates on restore when permission is granted.
  (An in-progress amount entry is not restored after process death — by design for v1.)
- PASS fix 17 (build 05:47 UTC): after kill -9 + relaunch the app re-locates (locate -> 31.22847,121.47822).
- Bug 18: first POI request right after a cold start sometimes fails with Amap 1902 (IOException) on the
  emulator network; 重试 recovers. Fix: one automatic retry for 1800–1902, friendlier message "网络不太稳定，点重试".

## Run 6 (14:1x Asia/Shanghai) — build 06:08 UTC (bug 18 retry, undo ellipsis, delete/restore logs)
- PASS bug 18 retry observed on build 05:52: `poi callback code=1902` -> "nearby io error 1902, retrying once" -> code=1000 n=25.
- PASS toast now below the top bar (frame in flow.mp4 / 06b-saved-toast.png).
- Undo pill shows "已删除 … ¥32.00 撤销" (seen in recording); tap timing on TCG emulator is flaky.
- PASS bug 18 cold-start retest (debug 06:08, launch 14:10:41): 1902 after 15.8s -> auto retry -> 25 POIs at 14:11:12, no error row.
- Release slimming: abiFilters arm64-v8a only (-PwithArmv7 adds armeabi-v7a), jniLibs.useLegacyPackaging=true
  (compressed .so), R8 + shrinkResources kept. Previous release (arm64+v7a, stored libs) was 70.3 MB.
- Release slim result: app-release.apk 24.6 MB (arm64-v8a only; libAMapSDK_MAP 34.5 MB raw -> 13.4 MB deflated).
- Emulator issue: after `adb uninstall` the release `adb install` / `pm install` hung in binder (package
  manager stuck; FallbackHome spinning). Framework restart (`stop; start`) to clear it.
- Secrets check (git index): Amap key not found, release password not found, no *.jks/*.keystore/*.pass/*.key/
  local.properties/build outputs tracked. Only the public debug keystore password "android" is in build.gradle.kts.

## Run 7 — signed RELEASE (R8, arm64-only, 24.6 MB) on emulator (arm64 libs via ndk_translation)
- Install: uninstall debug -> pm install (after framework restart) Success; signer SHA-1 5a2334db…a1b9 (release).
- PASS privacy screen (r01), runtime permission dialog (r02), skeleton loading (r02-loading-skeleton).
- PASS Amap with release SHA1: POI code=1000 n=25, map tiles + labels render (r03), location OK on 2nd try.
- Bug 19: first location right after the permission grant timed out (10s) -> default city. Fix: one retry
  before fallback (in code, verified in Run 8).
- Note: Amap prints one authErrLog "SERVICE_NOT_EXIST" at startup; map/search/location all authenticate
  and work, so it is an auxiliary service not enabled for this key (non-blocking). The SDK's own auth log
  prints the key; logcat output is not kept in the repo or reports.
- PASS release two-step flow: 诚物玩味 auto 购物 (chip row not scrolled, fix 10), 66 -> saved, total ¥66.00, pink ¥ pin (r04, r05).
- PASS release ledger + place detail (fix 12: visit rows show 今天 14:46 / 购物) (r06, r07).
- Bug 20: swipe-delete fired onDelete twice, and after 撤销 the restored row stayed in the red dismissed state
  (r08). Fix: fire once per swipe; undo generation resets the row's swipe state. Verify in Run 8.
- PASS (release 06:50) location right after permission grant succeeded first try (14:54:59).
- Bug 21: the map's first camera-idle (created at the default city before the fix arrived) re-searched
  人民广场 and left the camera there. Fix: a non-user idle >150 m from the known centre re-centres instead
  of searching; 在地图上看 updates the centre. Verify in Run 8.

## Run 8 — signed RELEASE 06:57 UTC (24.6 MB)
- PASS bug 21: cold start 15:01 -> locate OK -> nearby 25 at fix; map's initial idle at 31.2304,121.4737
  was ignored (no default-city search) and camera re-centred to 31.22847,121.47822.
- PASS two-step smoke: TAGSIU auto 餐饮, 9 -> saved, total ¥66->¥75, orange pin (r10).
- PASS bug 20: swipe-delete logs one 'deleted expense 2', 撤销 -> 'restored expense 2', row back in normal state, total ¥75 (r11).
- PASS dark mode (release): ledger + map + sheet dark, light status-bar icons, dark map style (r12, r13).
- PASS logcat: no FATAL / AndroidRuntime / ANR entries for the whole Run 8.
- Run 8 RESULT: PASS (signed release build, R8, arm64).

## Run 9 — 0.2.1 review fixes (branch review-fixes, signed RELEASE, emulator ml34 API 34 x86_64/TCG)
Build: `assembleRelease assembleDebug testDebugUnitTest lintDebug` OK; 25/25 unit tests pass (also with TZ=Asia/Shanghai, UTC, America/New_York, Pacific/Auckland); lint 0 errors. Screenshots: /workspace/mapledger-shots/f*.png (box).
- [x] Upgrade 0.2.0 (vc2) → 0.2.1 (vc3) over existing data via `pm install -r`: month total ¥75.00 kept (f01 → f02); later re-upgrades also kept data (f27, f33).
- [x] Online record in USD: $10 → ≈¥66.64, total ¥141.64 (f04, f05).
- [x] Primary currency CNY→USD: total $21.25 (=10 + 75/6.664); back to CNY: ¥141.64 again — amounts rebased from originals (f06, f07).
- [x] Ledger list, per-record original amount shown ($10.00 under ¥66.64) (f08).
- [x] Swipe delete + undo; found & fixed stale-row restore after an installment edit (SwipeRow now uses rememberUpdatedState); re-verified: edited ¥450 1/3 row restored as ¥450 1/3 (f28, f29).
- [x] Installment 6×¥600: edit from period 4 with "remaining" → periods 4–6 ¥500, total ¥3,300; settle from 4 → 4/4 ¥1,500 and earlier rows show x/4, total still ¥3,300; resize to 3 → 1/3, 2/3, 3/3 consistent (f15–f20).
- [x] Long-press pin (reverse geocode fails → "lat, lng" fallback name with '.' decimals), two offline records saved (f23, f24).
- [x] Replay: incremental route polyline + mover reach stop 2/2, no crash; Choreographer frame skips only (TCG) (f25, f26).
- [x] CSV export via SAF: new `coordSystem` column (GCJ-02 for Shanghai pins, empty for online rows) (f31, f32).
- [x] Dark mode settings + corrected privacy card text (map/search + FX are the only network use) (f34, f35); version shows v0.2.1.
- [x] Poster share: chooser opens (f38); after ClipData fix (83e7c4a) the chooser shows the rendered poster preview (f39). Poster rendered off the main thread, no ANR.
- [x] DEBUG build (debug.keystore; needs uninstall because the signature differs, so release data was wiped after the release tests): fresh install shows the new privacy screen (A2UI gone, 汇率联网 open.er-api.com point) (f40); online ¥20 record saved, total ¥20.00 (f44); no FATAL/ANR in logcat.
- [ ] Amap with the DEBUG key: also INVALID_USER_SCODE (f41) — neither cert SHA1 is currently accepted by the Amap key's console binding.
- [ ] Home-screen widget: NOT verifiable — this emulator image has no launcher (HOME = Settings FallbackHome), so widgets can't be placed; no alarm is scheduled without widgets (by design).
- [ ] Amap: map tiles render, but nearby/keyword search and reverse geocode return "地图服务鉴权失败" (INVALID_USER_SCODE) with the release key — Amap console SHA1/package binding must be fixed by the owner.
- [ ] iOS: syntax-checked with `swiftc -parse` (Swift 6.0.3 Linux) and CoordinateSystem unit-checked (Beijing 39.9087,116.3975 → 39.910103,116.403744; HK/Macau/Taipei/Kinmen/Tokyo = WGS-84; Shenzhen/Sanya = GCJ-02). Not built or run — needs Xcode.

## Run 10 — motion branch (cinematic effects), in progress
Plan: 0 foundation (effects toggle, reduce-motion, haptics) · 2 cinematic replay · 3 receipt save · 4 pin drop + ripple · 5 liquid morph · 6 tilt liquid glass · 7 3D report · 1 weather easter egg. Media: /workspace/mapledger-shots/motion/ (box).
- [ ] progress log below (one line per step)
- [x] step 0+6 code: MotionPolicy (effects toggle + system animator-scale 0 = off), Haptix (composition/waveform/view fallbacks), TiltState (rotation vector, accel fallback, low-pass), AGSL liquid-glass highlight on every glassSurface (33+), gradient highlight 31-32, none <31 — compiles
- [x] step 3+4 code: SaveCeremonyOverlay — physics pin drop (gravity, 3 bounces, squash, stick-in, spend-scaled size), ground ripple rings + AGSL map-lens ripple distortion (33+), receipt printing from pin head with escalating haptics, paper fold (rotationX 180° bottom half), arc flight into the ledger slot, month total held then rolls on landing — compiles
- [x] step 5 code: LiquidMorphOverlay — pin head melts/drips (4 wobbling droplets) and swells into the full-screen detail card via AGSL metaballs (smooth-min rounded-rect SDF, 33+) or Canvas shape morph; reverse on back/close back into the (re-projected) pin — compiles
- [x] step 2 code: cinematic replay — VM steers camera bearing along the route (low-passed shortest-arc) with 52° tilt, establishing swoop + orbit-on-arrival via animateCamera (MapCommand.Cinematic); glowing pen-nib + spark trail at route head; StopPop shop cards spring/flip out of each stop; at the end PosterMorphOverlay re-inks the route and flies it into a holographic persona poster (share / 收起) — compiles
- [x] step 7 code: Report3DScreen — this period's offline places as lit, extruded bars (height ∝ √amount, staggered grow-in, painter-sorted faces, hexagon shadows, glow caps, labels for top 5) standing on a perspective-mapped snapshot of the real map (setPolyToPoly); drag orbit / pinch zoom / tap select / idle auto-orbit; entry: 账本 '3D 月报' chip + Story '查看 3D 足迹月报'. Pure Canvas, no new dependency — compiles
- [x] step 1 code: weather easter egg — Open-Meteo WeatherService (0.1° coarse location, 30 min / 20 km throttle), WMO→RAIN/FOG/SNOW mapping; WeatherAmbience overlay: rain (slanted streaks + stick-slip glass drops with bead trails, merging; true map refraction via MapLens on 33+), fog (fBm noise sheets drifting, masked by a wipeable density grid that refogs after 1.6s), snow (3 parallax flake layers + fern frost dendrites from the edges, wipeable). Touch pass-through except「擦一擦」wipe mode (auto-exit 4s idle); sim pauses while camera moves. Settings: 电影级动效 + 天气氛围 toggles, 7 taps on version → hidden 实时/雨/雾/雪/关 preview; privacy texts mention open-meteo. Unit tests WeatherCodesTest, SpendScaleTest — compiles
- [x] full build: assembleRelease + assembleDebug OK, testDebugUnitTest 28/28 pass (25 old + WeatherCodesTest×2 + SpendScaleTest), lintDebug OK after @SuppressLint(WrongConstant) on Haptix.primitivesOk; release APK 25.04 MB (+73 KB vs 0.2.1)
- [x] test-found fix: TCG emulator renders ~1 fps (gfxinfo p50 1050 ms) and sensor HAL sat at 31% CPU → tilt sensors moved to SENSOR_DELAY_UI, update threshold 0.004, LPF 0.22; all custom frame loops/delays (ceremony physics, ripple clock, sparks, pop timing, 3D auto-orbit, weather sims, replay timings + animateCamera durations) now honour the system animator duration scale (MotionDurationScale / ValueAnimator.getDurationScale) like Compose tweens do — enables slow-motion capture on the emulator
- [x] test-found bug (pre-existing): long-press before the Amap engine had a projection opened the amount sheet for "0.00000, 0.00000" → AmapHolder ignores (0,0) long-press
- [x] effect 3+4 on ml34 (slow-mo, animator scale 10): pin falls, bounces, ground ripple rings + lens ripple, receipt prints at pin head, folds (paper back visible), flies to ledger, total rolls ¥8,327.50→¥9,615.50. Bug found: pins in the upper third printed the 214dp receipt partly off-screen and the flight arc left the screen → receipt scales to the head-room (0.55–1×) and the arc control point is clamped ≥64dp
- [x] a5e32d7: assembleRelease OK, testDebugUnitTest 28/28 pass, lintDebug OK; release installed on ml34 + speed-compiled
- [x] test-found build bug: incremental release build of a5e32d7 crashed on launch (AbstractMethodError MapProvider$ComposeDefaultImpls.Map$default — stale Compose-incremental artifact for AmapMapProvider). Not a source bug: clean build (-Pkotlin.incremental=false --rerun-tasks) fixes it; final APKs must always be built that way
- [x] KVM attempt: /dev/kvm opened (accel-check 'usable') but the host kernel oopses in kvm_arch_vcpu_create (kvm_spurious_fault in dmesg) and the guest never starts (qemu 0.5% CPU, no kernel output) → nested KVM is not actually usable on this box. Relaunched ml34 on TCG (ANDROID_I_WANT_MY_TCG=yes, -accel off) with -cores 6 -memory 4096; recordings stay slow-motion (animator scale 10)
- [x] clean release (a5e32d7 sources) launches without crash on ml34 → AbstractMethodError confirmed as incremental-build artifact
- [x] -cores 6 on TCG was worse (qemu stays ~105% CPU = one TCG thread; system_server/systemui/app ANRs, app main thread stuck in a Settings provider binder call) → back to -cores 2 -memory 3072
- [x] emulator stability: relaunch had dropped `-prop ro.hw_timeout_multiplier=20` → system_server watchdog restarts, vold SIGINT and ANR-kills of the app. Relaunched with it, and trimmed AVD sensors (gyro/magnetic/orientation/light/pressure/proximity/temp/humidity off, accelerometer kept → app uses its gravity/accel fallback) + gsmModem/camera off: sensor HAL went from 31–47% CPU to ~0
- [x] effect 3+4 re-verified on the fixed clean build (slow-mo ×10, video motion/e34_fixed.mp4): pin drops + bounces with shadow, ripple rings, receipt prints fully on-screen above the pin, folds, flies to the 本月 pill, total ¥9,615.50→¥10,903.50 after the impact (stills e4_drop, e34_fixed_receipt, e34_fixed_fold, e3_total)
- [x] effect 1 fog (hidden preview 雾, video motion/e1_fog.mp4): fBm fog veils the map, 「雾天 · 擦一擦」 → 「用手指擦掉雾气」, three finger swipes clear crisp bands, mode auto-exits after idle and the bands slowly refog; map stays pannable outside wipe mode (stills e1_fog, e1_fog_wiped)
- [x] test-found bug (effect 3): ReceiptFace used size(w,h) inside each h/2 fold half, so the face was squeezed to half height — total, barcode and the entire bottom half were never drawn, and the paper seemed to rise as a block instead of printing → wrapContentSize(TopStart, unbounded) keeps the full face. Snow made heavier for 大雪 (260 flakes, larger near layer, wider frost rim). Clean release build OK + installed (verification next)
- [x] effect 2 cinematic replay (scale 4, video motion/e2_replay.mp4): camera follows the route head, glowing route inks in behind the 柴犬 mover with sparks, StopPop cards (No.3 · 南京路 Apple ¥6,999 …) spring out per stop and fade. Tweak: the additive bloom saturated to a flat white disc on the light basemap → warm normally-blended 30dp halo
- [x] effect 2 ending (video motion/e2_poster.mp4, still e2_poster): at the last stop the route re-inks and the card grows out of its bounding box into the holographic persona poster (sheen sweep, 分享海报 / 收起). Fix: route area started at 96dp and overlapped the wrapped header → 150dp…72%
- [x] effect 1 snow (preview 雪, video motion/e1_snow.mp4, still e1_snow — recorded before the density tweak in 961b22e): three parallax flake layers drift with wind, fern frost dendrites grow in from the edges, 「大雪 · 擦一擦」 enters wipe mode; frost regrows after idle. Frost rim was thin → widened (see 961b22e)
- [x] test-found CRASH (effect 5): tapping a pin on API 34 crashed in RuntimeShader.setColorUniform — "attempting to set a color uniform using the non-color specific APIs: liquid" (metaball uniforms lacked layout(color)). Fixed the declarations, premultiplied the shader output, and the AGSL path is now wrapped so any shader/uniform failure permanently falls back to the Canvas morph instead of crashing
