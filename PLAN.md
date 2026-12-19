# FlatRaster plan

Last updated: 2026-12-17 (0.31: Puppet face picture; 0.30: triangle mesh; next: face album, `PLAN-puppet-next.md` section 2b)

## Start here

- **0.41 on the owner's phone (2026-12-19, recording 14:31, Drive folder Flatraster, not committed):** 58 pictures, **5.9 a second**, spacing 134 ms median (133/200 alternating as designed), one gap over 300 ms. Lips against the voice, closure by closure: 18 of 21 pictures fit a delay of -14 to 0 ms (in step within this method's 20 ms resolution); `fit.py` is rough with 20 usable pictures (best +50 ms, 16 to 19 of 20 agree from -50 to +120 ms). The 0.40 file measured by hand gave -13 to 0 ms too, so the mid-exposure correction is below what these recordings resolve. Lip timing is done unless the owner sees otherwise when playing back; next would be step 2 (mouth-only track) only if wanted.
- **0.41 (2026-12-19): the picture rate as set; pictures timed at mid-exposure.** The owner asked for steps (a) and (b) below. `FramePacer` (pure Java, `tests/FramePacerTest.java` in `tests/puppet_test.sh`): pictures due at a steady rate (next due = last due + interval), each the frame less than half a camera frame before its due time; after a stall it starts again from now, no burst. On made-up frame grids (with 1 ms jitter) the rate is exact: camera 15, 30, 10, 24 a second at 6, 12, 5, 2 pictures a second; at 6 a second on a 15 camera the spacing alternates 133 and 200 ms (mean 167; 0.40: always 200). `CameraSource.takenNs` adds half the exposure time and half the rolling-shutter skew (from each capture result) to the sensor stamp: the middle of the exposure in the middle row. Built and passed `tests/run.sh`; **not run on a phone**. Next: the owner judges playback by eye; a new recording through `tools/lips/fit.py` should show about 0 ms and 6 pictures a second.
- **0.40 on the owner's phone (2026-12-19): lips in step.** Two new Puppet recordings of the same words (13:54, 14:01, Drive folder Flatraster; not committed). `tools/lips/fit.py` (new): each 10 ms of voice called closed lips (quiet, or an m hum) or open, each picture closed (inner gap < 1/30 eye distance) or wide open (> 1/8), agreement per trial delay with 30 ms slack. Old 0.39 file: best 90 to 140 ms (18 of 19 pictures), as measured by hand. 0.40 files: best -80 to -10 ms (13 of 14) and -50 to -30 ms (27 of 34); by hand, closure by closure, on the first: -13 to 0 ms. So the picture is now 0 to about 40 ms early (sound slightly after the lips, the direction viewers tolerate; before: sound 120 ms ahead). A small early bias is expected: the sensor stamp is the start of the exposure. Aliases at +200 to +250 ms (one syllable later) score as high; ruled out by the 0.39 result and the size of the corrections. Pictures: 4.9 a second, one gap over 300 ms per file (0.39: 3.8 a second, 10 gaps of 400 ms). Still every 200 ms at 6 a second: the camera's frames come on a grid (15 a second: 133, 200 ms) and a picture waits for the first frame after 162 ms. Face bigger in these (eye distance 36 px, lip gap up to 10 px). Playback timing (`Player.heardMs`) can't be measured from files: judged by eye on the phone. **Possible next small steps:** (a) pace pictures by due time (next due = last due + interval, take the frame nearest to it), so 6 a second gives 6; (b) add half the exposure time to the stamp (SENSOR_EXPOSURE_TIME); (c) step 2, the mouth-only track, if the owner wants plosives finer than one picture.
- **0.40 (2026-12-19): lips in time with the voice.** The owner asked whether the lips can follow the voice precisely enough for lip readers (plosives), lean. Step 1 of the plan: the owner recorded Puppet at 6 pictures a second saying "ma ma ma, pa pa pa, ta ta ta" (shared via Google Drive, not committed: it shows the owner's face). `tools/lips/` (Lips.java: the voice decoded on the time line and the mouth per picture; timing.py: loudness against lip gap). The spectrum shows the sounds: m as a hum with closed lips (strong below 400 Hz, weak 0.5 to 2 kHz) at 1.84, 2.30, 2.84 s; p as a silent closure then a burst at 4.02, 4.56, 5.12 s; t as bursts strong above 3 kHz at 6.10, 6.62, 7.14 s. Each picture against those closures (closed pictures inside a closure, open ones inside a vowel) fits only for a picture delay of **100 to 135 ms** (picture later than the sound); the loudness correlation alone gives 220 ms but is noisy at this picture rate. Sound ahead of the lips by 120 ms is past what viewers accept (about 45 ms). Also: pictures came every 200 ms (not 167) with 10 gaps of 400 ms, 3.8 a second; one m closure fell in a gap and is missing from the recording. Lip gap 0 to 4.6 px at 120 x 160, eye distance 19.6 px. Causes and fixes (all at the source, no fixed offset): (1) `CameraSource.takenNs`: the frame's sensor time stamp (start of exposure; converted when the sensor clock is elapsedRealtime), not the arrival time; falls back to the arrival time if the stamp is in the future or over 0.5 s old. (2) `AudioCapture.firstSampleMs`: the voice's start from `AudioRecord.getTimestamp` (sample number and capture moment), not from when startRecording returned; falls back if more than 1 s from the old guess. (3) `Player.heardMs`: Puppet pictures are shown at the moment of the recording the speaker is sounding (`AudioTrack.getTimestamp`), not the player's own clock, so the output delay (Bluetooth more) is included. (4) The camera's speed range: at least twice the picture rate when the camera offers it (it took the slowest range, often 10 or 15 a second: pictures on a 100 ms grid, up to 100 ms old); the camera reopens when the picture rate changes and nothing is recording. (5) Status line while recording Puppet: time the models take per picture (average, longest), longest gap, camera delay, the microphone stamp minus the old guess. Built and passed `tests/run.sh`; **not run on a phone**: none of the Android time stamps can be tried here. **Next:** the owner records the same words again with 0.40 and shares it; `bash tools/lips/run.sh file.frv` should then show a delay near 0 and the status line tells why pictures go missing. If the models take over 150 ms, step 2 (a mouth-only track every 40 ms) needs a faster mouth finder first.
- **0.39 (2026-12-18): tidier screen, bulk delete.** The owner asked to declutter the interface by folding and grouping settings, and to allow removing several recordings at once. `assets/index.html` only (no Java change: bulk delete calls `remove` for each chosen file): six `<details>` groups (Recording, Picture, Faces, Puppet, Saving bytes, Sound), folded at first, open state kept in localStorage (`groups`), a one-line summary in each title row (`shape()`); settings that do nothing with the present choices hidden (bitrate for Exact and Puppet, Puppet recording settings for other formats, Face box without Hold face still, Denoise strength and noise sample without Denoise, voice sensitivity and hold without Silence: Skip); per recording Play, Share, More (Save MP4, Rename, Delete); a shelf title row with count and size and a Select mode (tick boxes, Choose all/none, Delete N with one question on the page giving count and size, Done; the live recording can't be chosen). Tested in `tests/ui_test.js` (new "groups" section; the older sections open all groups first and use More); `tests/run.sh` passes. **Not seen on a phone.** On the phone: is it easier to find things? Do the folded summaries read well on a narrow screen?
- **0.38.1 (2026-12-18): lips move again.** Owner's phone test of 0.38: "Lips do not move for some numbers. It does not register lip movement." Cause: `PuppetDraw.calm` treated the mouth opening and shutting from picture to picture (1 to 2 pixels at 160 x 120) as tremble and removed it; pictures closer than 400 ms (4 a second and more) are calmed, 2 a second are not, hence "some numbers". Fix: only `CALM_FACE` (eye corners, brows, nose tip, face sides) and the body are calmed; lips, lids and chin never. Test: a mouth opening and shutting at 6 a second and a blink play exactly as recorded (it fails with 0.38's calming). Re-measured at 6 a second: face zig-zag 0.62 to 0.56 (0.38: 0.43, lips included), mouth box 6.48 against 6.46 as recorded (0.38: 6.63), change beyond the real face -0.61. Lesson: the measure of 0.38 averaged the mouth into the face and missed it; the mouth needs its own check. **Not run on a phone.**
- **0.38 (2026-12-18): the smaller steps: calm points, lip exaggeration that does not fold.** The owner asked for steps 3 and 4 of the analysis too. Player only; files unchanged. Built and tested on a computer; **not run on a phone**. Measurements: "0.38" below.
- **0.37 (2026-12-18): less distortion in Puppet: two layers, and a full picture when the head turns.** The owner asked to think deeper about distortions and then to do the two steps proposed: (1) send the person mask with each key picture so the player moves the person and not the room; (2) a key picture when the head turns away from the key's pose. Built and tested on a computer; **not run on a phone**. Measurements and what to look at on the phone: "0.37" below.
- **0.36 (2026-12-18): the Puppet background follows turns and zooms; faint lines.** The owner asked for it after 0.35 (0.34 and 0.35 helped Exact, but Puppet's background between key pictures moved by a shift only). Also asked: lines almost transparent, a slight trace. Built and tested on a computer; **not run on a phone**. Puppet recordings of 0.35 and older no longer play. Measurements and what to look at on the phone: "0.36" below.
- **0.35 (2026-12-18): borders follow big hand-held moves with turns and zooms.** The owner asked to handle big hand-held moves with rotation. The motion model is now shift, turn and zoom (`globalModel`), with a second movement for blocks the first leaves unmatched (a person and the room behind them move differently when the phone moves: what the phone clip of `tools/pan` showed), unmatched blocks carried by the whole movement (no square steps), and the Exact coder's delta moved the same way (file version 6, `jni/flatmove.h`). Built and tested on a computer; **not run on a phone**. Exact recordings of 0.34 and older no longer play. Measurements and what to look at on the phone: "0.35" below.
- **0.34 (2026-12-18): colour borders follow the camera (motion compensation).** The owner saw on the phone with 0.33 that when the camera moves, the colour borders fray and fall apart. Cause: the filter's hold (a pixel keeps its old colour unless a new one fits clearly better, `HOLD`) took the old colour at the same place of the screen, so under a moving camera it kept colours that had already moved away. Now `flat_run` estimates the motion between pictures (light matched first, then the whole picture's shift, then a vector per block near that shift) and carries the old colours, and the "Ignore" history, along the vectors; the Exact coder codes each delta against the previous picture moved by the shift. Built and tested on a computer; **not run on a phone**. Exact recordings of 0.33 and older no longer play (file version 5). Not helped: big hand-held turns of a selfie camera (rotation, perspective). Measurements and what to look at on the phone: "0.34" below.
- **0.33 (2026-12-17): the face picture reaches from forehead to chin.** On the clip the old canvas (2.4 ED x 3 ED, eyes 1.25 ED from the top) ended 12 canvas pixels above the brows and above the chin (chin at canvas row 71 of 60), so the pasted face was cut by straight lines across the forehead and under the mouth (the "straight edge" open since 0.31). The canvas is now 3 ED x 5 ED with the eyes 2 ED from the top (60 x 100), marked in the FACE packet's first byte (`FacePicture.SHAPE` = 64 + ED); 0.31 and 0.32 face pictures still play; players before 0.33 skip the new ones (they show the key picture alone). Measured (section "0.33"): face error 7.3 to 5.6 (24% lower), 273 to 328 bytes per key picture. Fading the old canvas's edges instead was tried and made the error worse (it blends in the key's flat colours). Tests in `tests/PuppetTest.java` (the first byte, the old shape still plays, the forehead is covered); `tests/run.sh` passes. **Not seen on a phone.** Phone test: is the straight line across the forehead gone, and the one under the mouth? Is the face recognisable? Any pause at a key picture (making it takes about 40 ms on a computer instead of 30)?
- **0.32 (2026-12-17): face album, as a setting that is off.** `FaceAlbum`: with the recorder setting **Face album when recording** on, the recorder sends an album entry (a FACE packet after a POINTS packet, coded as an Exact delta against the key's face picture, changed only in the mouth and eye boxes, after a light correction) whenever the present face is further than `SEND` (3.5 canvas pixels, weighted: mouth opening, lip gap, mouth width, eyelids, nose position) from every face it has sent; at most 12 per key picture, 0.4 s apart. The player keeps every face it has, picks the nearest for each frame by the same rule (costs no bits) and warps only from that face's points. **Measured on two public clips it showed no gain** (section "0.32"), so it is **off by default**; off, files are byte for byte as in 0.31. The player always uses entries a file has. Tests in `tests/PuppetTest.java` (off by default, an open mouth is sent once as 19 bytes, not again, read back with nothing skipped, the player shows the dark open mouth, a closed mouth shows the key's face again, the background far away moves no more); `tests/run.sh` passes. **Not seen on a phone.** Phone test, only if the owner wants it: setting on, open the mouth wide, blink, come close to the camera; then play back with the setting off and compare. If it shows no gain there either, remove it.
- **0.31 (2026-12-17): face picture.** `FacePicture`: at each key picture the recorder sends a FACE packet (type 6, after the key's first POINTS packet): the models' frame turned and scaled so the eye centres sit at fixed places of a 48 x 60 canvas (eye distance 20), smoothed (5 x 5 bilateral), 12 colours of its own (k-means), 3 x 3 majority, outside the head outline one more colour, coded by the Exact coder (`Exact.encodeMap`, new native). The player pastes it into the key picture once (`PuppetPlayback`), soft edge, only inside pixels count (no dark rim). Placed by the face points as decoded, so both sides agree to the bit. Same codec 6; 0.30 skips the FACE packet. Tests in `tests/PuppetTest.java` (eyes show, nothing changes away from the head, no dark rim, repeatable, through a file); `tests/run.sh` passes. Measured (`tools/face/run.sh`, section "0.31"). **Not seen on a phone; started on the owner's word before the 0.30 phone test.** Phone test: (1) is the face recognisable now? (2) the 0.30 points (head turns, head does not bob); (3) the status line shows "face picture N B"; (4) any pause when a key picture is made (the face picture takes about 25 ms on a computer, more on a phone). Open: a straight edge across the forehead where the face picture ends; at 320 x 240 the face picture is softer than the picture (canvas 48 wide, face about 70); either could be tuned after the phone test.
- **0.30 (2026-12-17): triangle mesh warp.** `PuppetDraw.field`: Delaunay triangles over the present points (face, body, head anchors), each pixel moved by its triangle's corners (barycentric), outside the triangles the movement of the nearest outline point, then the same fade (R1, R2) and limit (MAXMOVE) as before; head anchors fitted on `PuppetDraw.SKULL` only (eye corners, brows, nose, sides, chin less the mouth opening). Same format and bytes as 0.29. Tests in `tests/PuppetTest.java` (Delaunay properties, no pixel moves further than the points, an opening mouth moves nothing above the nose, closed lips); `tests/run.sh` passes. Measured on real frames (`tools/mesh/run.sh`, section "0.30" below). **Not seen on a phone.** Phone test: (1) turn and move the head: does the face move whole, without tears? (2) talk: does the top of the head stay still? (3) anything new that looks wrong. Agreed order with the owner (2026-12-17): 0.30 mesh, then 0.31 face picture, then 0.32 face album (`PLAN-puppet-next.md` 2b), each tested on the phone before the next.
- **0.29 (2026-11-18): ideas 1 and 2 of `PLAN-puppet-next.md`, plus lips.** Background follows the camera (`ShiftEstimator`, third object of the point coder, `PuppetDraw.shift`), smooth playback with interpolation at 12 frames a second and a 0.6 s cross-fade between key pictures (`PuppetPlayback`, which `Player` now uses for Puppet files), setting "Lip movement when playing" (`PuppetDraw.lipGain`, default x1.6). Puppet is codec 6 (0.19 to 0.28 files refused). Tests: shift found exactly on a synthetic shifted texture with a moving person, a flat picture does not wander, shift/lip-gain/interpolation/no jump at a key/cross-fade in `tests/PuppetTest.java`; `tests/run.sh` passes. **Not seen on a phone.** Phone test list: (1) walk or turn the phone while recording: does the background follow, is the person left alone? (2) a long recording with Full picture every 5 s: is the change between keys smooth now? (3) talk with Pictures per second 5 and Lip movement Stronger: are the lips readable? (4) speed: two models plus the shift search per picture. Idea 3 onwards of `PLAN-puppet-next.md` (vector shapes, vector face, face patch) remain for later.
- **Puppet: state and ideas for later are in [`PLAN-puppet-next.md`](PLAN-puppet-next.md)** (written 2026-11-18 at the owner's request: background that follows the camera, cross-fade between key pictures, vector shapes for the background, vector face, lips, face patch, smoothing, radio; with estimates marked as such and the order the owner will decide). Current version 0.29 (end of the week 2026-11-18; the next idea the owner asked for is the ink-and-watercolour background, section 2a).
- **0.28 (2026-11-18): Puppet lines setting and rates.** Owner asked what to do with the puppet lines now that the person's picture is warped: they stay as a playback setting (`PuppetDraw.lines`, "Puppet lines when playing": mouth and eyes (default), all, none), drawn thin, semi-transparent and contrast-adaptive (what landmark overlays usually do); "Full picture every" gained 2 s and 5 s; "Pictures per second" gained 4, 6, 8, 10 (the code allowed 15 already). Ideas the owner raised, not built, to discuss (no rush, his words): background as vector shapes, an animated background, a vector face. See the answer in the session: cheapest first: (1) a global shift of the background per picture from camera motion (2 to 3 bytes), (2) cross-fading between key pictures on playback (free), (3) vector shapes for the background (needs a measurement against the coarse colour blocks, which cost about 100 to 200 bytes), (4) a vector face only if the raster face stays unsatisfying. `dist/FlatRaster-0.28.apk`; tests pass.
- **0.27 (2026-11-18): the heart-shaped top of the head.** Owner on 0.26: improving; worst is the top of the head turning concave (heart shaped) when he raises his head. `tests/PuppetTest.java` now builds a realistic face (`realFace`) and raises it by 8, 16 and (10, -12) pixels and nods it back (scaled 0.85) with a row of dots across the top of the head: with 0.26 the row bent by 4.3 and 7.6 pixels (the middle moved 11.6 for a raise of 8: a spline overshoot caused by the eight fixed border anchors), with 0.27 it stays straight within 0.5. Changes in `PuppetDraw.warp`: no border anchors, `headAnchors` by an affine least-squares fit, the movement limit (`MAXMOVE` 0.25 of the width) scales the whole field. Next levers if the owner still sees faults: weak lips (amplify the mouth movement in the drawing; a bigger picture size), a smoother look at the fade edge between head and background. `dist/FlatRaster-0.27.apk`; `tests/run.sh` passes.
- **0.26 (2026-11-18): Puppet lips and forehead.** Owner on 0.25: the face sometimes distorts (concave on top) and little lip movement is captured. Causes found in the code: no face point above the brows, so the spline bent the forehead and hair; only two inner-lip points, and positions in steps of 1/160 of the width (1 pixel at 160 wide), as big as a mouth opening. Changes: face 22 to 30 points (mesh 37, 267, 84, 314, 82, 312, 87, 317 added), units 1/320, mouth drawn as outer and inner outlines, `PuppetDraw.headAnchors` (four virtual points above the face carried by a least-squares similarity), codec 5 (old Puppet files refused; a stored setting of 4 is mapped to 5). On the made-up scene points cost 25 B a picture; on real faces expect about 40 to 50 (was 29). **Not looked at on real frames.** `tests/run.sh` now puts its temporary files under one directory and removes it at the end (hold_test left 1.2 GB per run in /tmp and filled the container's disk twice). To check on the phone: mouth opening and closing while talking, a head turn, a nod; if the lips are still weak, the next lever is amplifying the mouth movement in the drawing (it is real but small at 160 x 120) and a bigger picture size. `dist/FlatRaster-0.26.apk`.
- **0.25 (2026-11-18): Puppet warps the person in the key picture** (owner: yes, after asking whether the background should warp: it should not). `PuppetDraw.warp`, called by `Player`: spline from the current points to the key's points (the first POINTS packet after each KEY, per object), border anchors, movement fading to zero beyond 22% of the width from the nearest point and capped at 15% of the width, nearest-pixel sampling so flat colours stay flat. Tested numerically (`tests/PuppetTest.java`: no movement = unchanged picture, a dot at the face follows 6 pixels to 86.0, a far dot does not move, a huge movement is limited). **Not looked at on real frames** (the scratch frames were lost when the container's disk filled; the research warp twisted faces on big head turns in `tools/edge`, which is why the movement is capped), so the owner's phone is the visual test: watch a head turn and a nod, and a mouth opening. If it looks wrong, the constants `R1`, `R2`, `MAXMOVE` in `PuppetDraw.java` are the knobs, or the call in `Player.java` can be removed (the lines alone are 0.24). `dist/FlatRaster-0.25.apk`; tests pass.
- **0.24 (2026-11-17): Puppet playback at full colour.** The owner said the grey background stayed: `PuppetDraw.draw` washed the key picture out to 60% over white (made for the ghost, not needed after the cut-out). Now full colour, lines outlined in white. If the cut-out is missing (status line says so) the ghost of the person is visible again. `dist/FlatRaster-0.24.apk`; tests pass. Housekeeping: the cloud container's disk filled up (the 1.1 GB of test clips and intermediates in `tools/edge/out`); they were deleted, `bash tools/edge/run.sh` re-downloads them (about 25 minutes, 4 GB).
- **0.23 (2026-11-17): Puppet animation fix (guess, not yet confirmed).** Owner's report on 0.22: the cut-out is correct but nothing is animated. Cause (probable): 0.21 asked the pose model for the person mask on every frame; `PuppetEncoder.cameraFrame` swallowed any exception as "nobody found", which gives exactly a key picture with no moving points. Fix: the per-frame models are as in 0.20 (which animated), a second pose model with masks (IMAGE mode, `Landmarks.addMask`) runs only for a key picture, and every failure is shown in the status line ("POINTS FAILED: ...", "face found/not found, body found/not found"). **If it still does not animate, ask for the status line text and the `.frv` file first** (count POINTS packets and their sizes: 2 to 3 byte packets mean no points were found). `dist/FlatRaster-0.23.apk`; tests pass; the Android parts have not been run here.
- **0.22 (2026-11-17): fixes after the owner's 0.20 recordings.** `dist/FlatRaster-0.22.apk`. (1) `PuppetEncoder.requestKeyFrame` is ignored: the filter asked for a key on every palette rebuild, which made 4 of the 5 keys in a 25 s recording (settings page minimum is 10 s). (2) Every recording starts with `Flat.reset` (new colours picked from the scene), asked for by the owner. (3) The status line (`describeEncoder`) of a Puppet recording says "key with cut-out (person mask WxH)" or "key WITHOUT cut-out: <reason>": the owner said he could not see the cut-out; **whether MediaPipe's mask works on the phone is still unknown**; the first thing to read next time is this status line (or the reason in it). The live screen during recording never shows the cut-out (it is the filter's picture); only playback does.
- **0.21 (2026-11-17, Sonnet): Puppet with a person cut-out and a coarse background** (owner chose the defaults: viewers should recognise the owner and see they are talking; the file small enough for DATAC1 in about 2 minutes, about 7 kB for 30 s; a real posterized face in the picture is allowed; background "minimal data" so one can tell a forest from a spaceship). `dist/FlatRaster-0.21.apk`; `bash tests/run.sh` passes; **the mask code (`Landmarks.java`, `setOutputSegmentationMasks`, `ByteBufferExtractor`) has never run on a phone**; if it fails the key picture falls back to the whole filter picture. Decision on edges: not used (a coarse colour map is about 100 to 200 B and tells the place by its colours; an edge map of a real scene was about 1 kB). `jni/exactjni.c` `encodeMasked`: the background pixels of every block x block square take the most common colour of that block's background pixels (block = width/20, 8 at 160 x 120). Not done: higher resolution for the face inside the key; a small face patch when the expression has changed a lot (about 150 B each); a "live" mark; smoothing the puppet between pictures. Owner's recordings so far: 0.19 22.8 s 13.4 kB, 0.20 25.2 s 9.1 kB (keys 2.8, points 2.0, voice 4.3 kB; keys every 5 s, so a 30 s interval saves about 2.2 kB). To try: full picture interval 30 s, Pictures a second 2, Colours 12 or 16 (more colours make the face more recognisable), Skip silence.
- **0.20 (2026-11-17, Sonnet): Puppet smaller.** `dist/FlatRaster-0.20.apk`, installs over 0.19; tested on a computer (`bash tests/run.sh` passes), not run on a phone. From the owner's 0.19 recording (22.8 s, 13.4 kB: key pictures 4.7 kB (5 of them, interval 5 s), points 5.5 kB (82 packets, about 3.7 pictures a second, 66 B each), voice 2.0 kB, packet headers 1.2 kB). Changes: body points 25 to 8 (BlazePose 11 to 16 and 23, 24), position step 1/320 to 1/160 of the width (re-encoding the owner's real points: 5458 B became 2395 B, 29 B a picture), short packets (`.frv` version 4, `FrvWriter.writeShort`: 6 or 7 bytes instead of 12, absolute time at key pictures, relative between; damage costs one packet, tested). 0.19 Puppet files are refused with a message; 0.18 Exact files (version 3) still play. **Settings advice that needs no new build:** full picture interval 30 s and 2 pictures a second. Expected for a 22 s clip: about 1 kB for one key picture, 1.3 kB of points, 2 kB voice, 0.5 kB headers: about 5 kB. **Visible flaw still open:** the person is a faded ghost in the key picture (needs a person cut-out model, ROADMAP.md 7.5 "first neural step"); the background is not drawn as edge lines (option, costs more per key picture).
- **0.19 first phone report (owner, 2026-11-17): Puppet works on the phone.** Recording of 22 s: 13 kB in the file, 4.71 kbps in all (voice included); "it followed my head perfectly well". So the MediaPipe models start and run on the phone, in Java, and the points follow the head. Not yet reported: mouth, arms, playback smoothness, speed. **The size is more than expected** (points about 30 B a picture and a key picture every 10 s should give 2 to 5 kB with voice at 160 x 120); likely causes, to check with the settings used (picture size, pictures a second, full-picture interval): a bigger picture size (a 320 x 240 key picture with real camera noise is several kB, three of them in 22 s), more pictures a second, real points noisier than the made-up test. Next: get the file (or the settings), measure what is in it (bytes of KEY, POINTS, AUDIO packets), then cut: smaller key picture, longer key interval, coarser point step.
- **0.19 (2026-11-17, Sonnet): the neural route, first working version: Video format "Puppet"** (`PLAN.md` "For later: neural network solutions", the puppet stream). `dist/FlatRaster-0.19.apk`, signed with the project key, installs over 0.18. **Built and tested on a computer; the MediaPipe part has never run on a phone or in Java at all** (it needs Android; only its Python twin and the same models were run here). How it works: `Landmarks.java` runs MediaPipe's face landmarker and pose landmarker (lite) on the camera frame (rotated and mirrored like the filter's picture), keeps 22 face points (marks.FACE_IDX) and BlazePose points 0 to 24; `PuppetEncoder.java` writes a KEY packet (Exact picture) at the start and every "full picture" interval and a POINTS packet (type 5) per picture, coded by `jni/motion.c` (a C port of `tools/edge/motion.py`, byte-identical, `tests/points_test.py`); `PuppetDraw.java` draws the puppet for `Player` (key picture faded to 40%, orange frame). `.frv` version 3, codec 4. Hold face still is switched off in this mode (the points are in the whole camera frame). Telemetry: MediaPipe's own statistics logger is replaced by a class that does nothing (`src/com/google/mediapipe/...`, `third_party/mediapipe/get.sh`, which fetches the pinned libraries and models by SHA-256). Libraries: arm64-v8a only (23 MB APK); other processors get a message. Sizes on a computer: points about 30 bytes a picture (1.8 kB for 60 pictures at 2 a second in the test), plus key pictures 0.3 to 1.4 kB each at 160 x 120. Tests in `tests/run.sh`: `points_test.py`, `puppet_test.sh`. A real-landmark drawing check is in the session notes (the puppet looks right on real frames). **Not done:** SAVE MP4 and sending over radio for Puppet files; hands' fingers (hands only as the pose model's wrist points); smoothing between pictures (the puppet moves at the picture rate); the person is still in the faded key picture; anything on a phone.
  **Phone test list for 0.19:** (1) Video format Puppet, Picture size 160 x 120, record 30 s talking in front of the camera; does it start (a message appears if the models cannot start)? (2) Play it back: is the puppet where you are, does the mouth open when you talk, do the arms follow? (3) File size in the list. (4) Speed: does the camera stay smooth at 2 pictures a second? (5) Anything on the screen that says what failed, pasted back.
- **Owner's direction, stated 2026-11-17 (after 0.18): the wanted work is the neural route in "For later: neural network solutions" below** (pose/face "puppet" stream, learned video codec and face re-animation), accepted by the owner as the plan. The Exact format of 0.18 and the edge-drawing codec of `PLAN-edge.md` were not that and are not the goal; do not extend them further. First step for the next session: ask the owner which of the options in that section to start with (the plan says: puppet stream first, then learned codec / re-animation), then do it as a bounded computer experiment with few measurements, and check ROADMAP.md D9 and section 9 (do not invent content) with the owner, who may overrule them. Reuse from this week: MediaPipe landmarks (`tools/edge/marks.py`, needs libegl1), the clips and rig in `tools/edge/`.
- **0.18 (2026-11-17, Sonnet): the working tool, first step: Video format "Exact".** `dist/FlatRaster-0.18.apk` (signed with the project key, installs over 0.17, 16 KB aligned libraries). Built and tested on a computer; **nothing of it has run on a phone**. What it is: the stage 6a exact coder ported to C (`jni/flatcode.c`, `jni/exactjni.c`, `Exact.java`, `ExactEncoder.java`, `PictureEncoder.java`), a new setting **Video format: Exact** (default stays "Best available"), `.frv` version 3 (header codec 3; version 2 files still play; each KEY/DELTA packet is one picture of the coder). Recording takes the filter's picture and palette straight into the coder, no phone video encoder and no bit rate setting; playback decodes and shows it with the smooth enlarging (tolerance 0). Tests: `tests/flatcode_test.py` (C and Python give identical bytes on made-up maps and on the real filter's pictures, ASan/UBSan, cut and corrupted data), `tests/exact_test.sh` (filter, then exact coder, then `.frv` version 3 write and read, then decode: every picture identical; damaged packets do not crash), both in `tests/run.sh`. **Not done:** SAVE MP4 for Exact files (refused with a message), sending over radio (`PLAN-radio.md`; the file is what `Fountain`/`RadioLink` would send), short packet headers (each picture costs 12 bytes of packet header: 60 pictures = 720 B, about 12% of a clip; the plan's task 2.1 has the short header design), and any measure on the phone.
  **What to expect, honestly:** on the made-up scene at 160 x 120, 8 colours, 2 pictures a second, 30 s is 5.3 kB of pictures (6.0 kB in the file), a fraction of the 11.9 to 18.2 kB the phone's own encoders needed at 320 x 240 in the 2026-11-16 self-test. **But on real camera clips (PLAN-edge.md section 9, `tools/edge/sweep.py`) the exact coder was often larger than computer x264**: 160 x 120, 8 colours, 2/s, exact against x264: C1 8.0 against 5.2 kB, C3 4.1 against 3.7, C4 19.8 against 8.1, C5 18.3 against 10.8 (phone encoders were 1.5 to 2x a computer's). Camera noise flickers the borders and the lossless coder pays for every flicker. Fewer pictures help most: at 1 a second, 4 colours, 160 x 120 the exact coder was 1.2 to 6.5 kB per 30 s on those clips, and 128 x 96 at 4 colours 1/s 1.0 to 4.8 kB, but the face is then a blob. Expect 4 to 20 kB per 30 s on a real phone at 160 x 120 depending on light and noise; the owner's recording will say. A lossy delta (let flicker pass) is the next thing to try if it is too big.
  **Phone test list:** (1) Settings: Picture size 160 x 120, Video format Exact, record 30 s talking; look at the file size in the list (the status line says "Exact 160x120") and play it back. (2) The same with Best available; compare sizes and looks. (3) Pictures a second 1 and 2; Colours 8 and 4. (4) Hold face still on (it keeps the background flat, which is what makes this small). (5) Self-test as before.
- **PLAN-edge.md phase 1 was run (2026-11-17, Sonnet): gate G1 NOT passed, and the session STOPPED for a stronger-model session.** Results in `PLAN-edge.md` section 9 and `tools/edge/results.md`. In short: on real clips the picture is 2.4 to 9.9 kB per 30 s with the plan's design (4 to 5 times the 2.0 kB target; only a held key picture, no motion, gets under it) and the 0.17 fallback is 3.0 to 10.8 kB at its best, so neither reaches the target. MediaPipe cannot find faces in posterized or drawn pictures (0 to 17% of frames on three clips), so the legibility measures cannot decide criteria 2 and 3; the warp also fails visibly on large pose changes. C2's source clip is only 1.2 s. Not started: phases 2 to 4. **Owner decision 2026-11-17: the picture budget is raised to 4.0 kB per 30 s (clip with voice about 5.5 kB, about 90 s on DATAC1, 4.2 min on DATAC3); see `PLAN-edge.md` section 1.** **Stage 1 refresh rule tried (2026-11-17): no good inside 4 kB except for a still camera; recommendation: postcard (one key picture plus voice) first, see `PLAN-edge.md` section 9.** Needed before going on: a legibility measure that works on drawings (or an owner look at `tools/edge/out/*.edge.mp4`, which are not committed), and a decision on whether to lower the target (for example a postcard: one key picture plus voice) or raise the budget. Nothing in the app changed.

- **Next work: `PLAN-edge.md` (2026-11-17), the owner's edge-drawing codec, written as tasks for a Sonnet session.** The owner's decision: send over FreeDV DATAC1 now, DATAC3 later, as an upgrade of FlatRaster. That leaves about 530 bit/s for the picture (a 30 s clip with voice on air in 60 s), 2.3x less than the best computer encoder on 0.17's test. Phase 1 is a computer measurement with a pass rule set in advance (gate G1). It uses public codec test clips (section 4), so it needs nothing from the owner. Nothing of it is built yet: start a new session on Sonnet with "Read CLAUDE.md, then PLAN-edge.md, and do phase 1".
- **0.17 (2026-11-17) holds the face still and flattens the background** (stage 6b, ROADMAP.md 7.3 items 2 and 4, asked for by the owner). Built and tested on a computer; **nothing in it has run on a phone**; APK `dist/FlatRaster-0.17.apk`, installs over 0.16. The plan, the measurement and the open work are in "0.17: hold the face still" below. In short: new settings **Hold face still** (default Off) and **Face box** (default Head). On a made-up talking head, with a face detector that trembles by 3 pixels, 30 s needs **27 to 43% fewer bytes** with the face-only box and 8 to 34% fewer with the head box, and 83% fewer changed pixels per picture with the face-only box, with the mouth still followable (r 0.97) and the eyes better visible.
- **What the owner should look at on the phone** (in this order; the phone's face detection is needed, so use the front or back camera that says "Waiting for a face" then "Holding the face still"):
  1. Hold face still On, Face box Head, then Face only: does the face stay put? Is the flat grey around it acceptable? Does it follow when you move your head, and recover when you turn away and come back?
  2. Record 30 s of talking with it On and with it Off, same place: compare file sizes (the plan expects 25 to 45% smaller) and watch both. Does the mouth read as well?
  3. A phone held in the hand, then standing still.
  4. RUN SELF-TEST and paste: new line "Holding the face still: ... ms to follow the face in one camera frame". On a computer it is 0.04 ms.
- **The Faces setting of 0.15 (rest in half or a quarter of the colours) cost bytes in this test**: +26% exact, +11% x264, +11% svt-av1 against doing nothing, because its box follows the detector's trembling and jumps on a 32-pixel grid, and every jump moves a long border. Hold face still makes its own box that follows the window, which does not jump. **Recommendation: leave Faces at "No special treatment", and use Hold face still instead.** Not changed in the app without the phone.

- (0.16, earlier the same day:)

- **0.16 (2026-11-16) is the first part of stage 6b of `ROADMAP.md`: a better picture from the same bytes, and the case for a smaller picture.** Built and tested on a computer; **nothing in it has run on a phone.** APK: `dist/FlatRaster-0.16.apk`, installs over 0.15.2. What is in it, with the figures, is in "0.16" under "What was measured" below. In short:
  1. **Camera frames: Join all** (new setting, on). The camera makes 15 to 30 frames a second and the app kept one in every 3 to 60. Now the last six between two pictures are joined into the picture: it starts from the sharpest and averages the rest in where they agree. On the self-test scene: borders 3 to 12% shorter, 1 to 16% fewer bytes depending on noise; with a shaken hand 42% fewer bytes and 20% shorter borders.
  2. **Picture on screen: Smooth** (new setting, on). The picture is enlarged with smooth borders instead of blocks, live and when playing. It changes nothing in the recording. The face is 9 to 21% nearer the truth than as blocks.
  3. **Border rounding is left out at 160 x 120.** It wiped out eyes and mouths there (face 4.8% off the truth with it, 2.6% without). The Borders setting says so when that size is chosen.
  4. **160 x 120 needs 45 to 55% fewer bytes than 320 x 240** (4.1 against 9.1 kB for 30 s with the exact coder, 4.0 against 8.4 with x264, 3.4 against 6.2 with svt-av1), and shown smooth it is 2.6% off the truth where 320 x 240 as blocks was 1.8%. For a radio link the small size is now the one to try first. The default size is not changed.
  5. Tried and dropped: counting the pixels of the face box several times when the palette is chosen ("faces first", ROADMAP.md 7.2). No gain on the test scene: the camera's box is head and shoulders, and half of it is wall.
- **What the owner should look at on the phone**, in this order:
  1. Live picture and playback with Picture on screen Smooth, then Blocks. Is Smooth better? Does the picture stutter or lag behind?
  2. Camera frames Join all, then Use one, same scene, phone in the hand. Are borders steadier with Join all? The line under the clock says how many frames were joined, and when a sharper earlier one was shown.
  3. Picture size 160 x 120 against 320 x 240, both Smooth: is the small one good enough to read a face? Record 30 s of each and compare the sizes.
  4. RUN SELF-TEST again and paste the report: it has a new line with the time the phone needs to store a camera frame and to enlarge a picture. On a computer these are 1.8 ms and 20 ms.
- **Not done of stage 6b** (ROADMAP.md 7.2, 7.3): local contrast in the face box, a grey palette, crop to the face, holding the eyes still, sketch mode, still background. Crop to the face comes with a caution from stage 6a: a still background costs almost nothing in delta pictures, so cropping saves mainly on full pictures; what a small picture saves is measured in point 4 above.

- **Stage 6a of `ROADMAP.md` is done (2026-11-16, on a computer, nothing in the app changed): the purpose-built picture coder was measured, and by the rule set beforehand it should not be built as the video coder.** A prototype (`tools/coder/flatcoder.py`) codes the posterized pictures exactly. Its full pictures are small (290 bytes for the self-test scene, where the phone's encoders made 900 to 1500), but its delta pictures are bigger than a video encoder's on every moving scene, so 30 s of the self-test scene is 9.1 kB: less than the phone's 11.9 to 18.2 kB, more than the 5.8 to 7.9 kB that computer encoders of the same formats need. Table, limits and recommendation: "Stage 6a" under "What was measured" below. **D8 waits for the owner.** Stages 6b and 6c are not started.

- **Review and big plan for both apps (2026-11-15): `ROADMAP.md` in `apk-codec2-recorder`.** The owner's decisions are in its section 2 (D2 to D10 as recommended; **D1 was decided 2026-11-16: one repository**). For FlatRaster it proposes: one repository with Codec2 Recorder and a shared core; free legibility steps (sharpest picture, averaging, face-first colours, smooth upscaling); face crop and a sketch mode; measuring a purpose-built coder for flat pictures against AV1; a "postcard" (one picture and a voice message) as the first radio product. It supersedes `PLAN-radio.md` if accepted.
- **Stage 0 of that roadmap is built here as 0.15.2 (2026-11-15, Sonnet 5.5): a Self-test panel** (button "Self-test" under the controls). RUN SELF-TEST (about a minute) times the voice chain and DRED coding and playing on the phone, times the posterize filter on a made-up camera scene, and for AV1, HEVC and H.264 lists the phone's encoders (software or hardware, lowest bit rate) and reports what the app's own `VideoEncoder` really produces from that scene at 5 and 2 kbit/s asked: bytes, real kbit/s, full-picture size, time. SAVE TEST CLIP records 30 s of the microphone with no processing by the app (Download/FlatRaster). COPY REPORT copies it and SHARE REPORT sends it; the report is also kept inside the app. Code: `PictureTest.java` (filter, no Android), `VideoTest.java` (encoders), `SelfTestRun.java` (phone side), and `src/pl/dyktafon/SelfTest.java`, which is copied from Codec2 Recorder's file of the same name (identical except `public`; stage 1 merges them). Tested on a computer: `bash tests/selftest/run.sh` (also in `tests/run.sh`), and the page panel in `tests/ui_test.js`. **Not tested on a phone**: `VideoTest` and `SelfTestRun` use Android's encoders and microphone. The scene is synthetic, so real camera noise will cost more bytes than the report shows. **First phone report, 2026-11-16 (Xiaomi 2602BPC18G, Android 16, arm64, 0.15.2): everything passed.** Voice speed as in the recorder (DRED coding 220x, playing 26x, recording 65x real time). The posterize filter takes 21 ms a picture (47 a second possible; the app uses 2). Encoders on this phone: H.264 and HEVC in software and in the camera chip (MediaTek), AV1 in software only; all accept 320x240 and bit rates down to almost 0. The app tries software first, so on this phone it uses AV1 software, and the chip encoders were not tested. **None of them keeps to a low bit rate.** On the made-up scene (30 s, 2 pictures a second, 3 full pictures), asked 5 kbit/s: H.264 3.77, HEVC 4.85, AV1 4.75 kbit/s really; asked 2 kbit/s: H.264 3.18, HEVC 3.93, AV1 3.97, so about double the ask. Full pictures are 0.9 to 1.5 kB each. H.264 made the fewest bytes here (11.9 to 14.1 kB per 30 s), AV1 the smallest full pictures but larger delta pictures. This confirms the estimate in ROADMAP.md 6 and 7.1 that 30 s of video is about 12 to 18 kB, too big for a radio link as it is, and supports measuring a purpose-built coder (stage 6a). Caveats: the scene is synthetic (real camera noise will cost more), one scene only, and the choice of default codec should not be changed on this alone. The report file is `selftest_2026-11-16_01-20-34.txt` on the phone. It also answers which encoder the phone gives and at what real bit rate (ROADMAP.md 7.1).
- Current version **0.17** on `main`, APK in `dist/` (0.16 joined camera frames and smoothed the screen picture; 0.15.2 was 0.15 plus the self-test). Since 0.13 the voice is DRED (Codec 2 is gone; `.frv` files from 0.12 or older don't play), 0.14 put the voice in step with the picture, 0.15 gave it the sound settings of Codec2 Recorder. None of 0.2 to 0.17 has been tried on a phone, apart from the self-test of 0.15.2.
- Next real step: **the owner's phone test of 0.15**: recording with voice, playback in step, SAVE MP4 (its sound is now AAC at 16 kHz, untried on the phone), the sound settings, a Bluetooth microphone.
- Older note, superseded by `ROADMAP.md` (its stage 6d takes the transport from the shared core; the order of work is the roadmap's): sending `.frv` over radio. Take the modem library and file transport from Codec2 Recorder (`third_party/codec2-1.2`, `fdvflags.sh`, `jni/fdvjni.c`, `Fountain`, `RadioLink`); see `PLAN-radio.md` and its 2026-11-14 update. Codec2 Recorder 2.8 also has RADE voice messages (`libvoice.so`, `third_party/rade_c`, `radeflags.sh`); whether FlatRaster wants them is the owner's call.
- Before stating what exists, fetch and list all branches. Keys: attach `apk-signing-keys`, folder `apk-flatraster`. Build: the Android SDK from Codec2 Recorder's `setup.sh` works here too (`source env.sh` there, then `bash build.sh` here). Run `bash tests/run.sh` before delivering (needs numpy, opencv-python-headless, Playwright).
- Hand the APK to the owner as a file in the chat as well as in `dist/`, and end the session with this plan updated and the work on `main`.

## Status

| Part | State |
|---|---|
| Record posterized video + Codec 2 voice to .frv, play, save MP4, share | 0.1 reported working on the owner's phone |
| Flip camera button | Built, waiting for phone test |
| New colours on a timer, with a full picture at each change | Built, waiting for phone test |
| Full-picture interval, skip silence, clean-up strength | Built, waiting for phone test |
| Ignore repeating movement, skip still pictures | Filter tested on a computer (leaves and walker scene), waiting for phone test |
| Faces in full colours, rest in fewer colours (camera's own face detection) | Filter tested on a computer; face boxes from the camera not tested anywhere |
| Smooth borders: hold rule based on the border, not on each pixel's past (0.7) | Filter tested on a computer, waiting for phone test |
| Border rounding (5x5 most-common-colour filter), on by default from 0.8 | Filter tested on a computer, waiting for phone test |
| New colours every picture: brand-new palette each picture, each new colour attributed to the nearest previous colour if close enough (0.11) | Filter tested on a computer; cost 5 to 32% more bits than locked colours there. Needs the phone to judge |
| Exposure and white balance lock while recording | Built, not tested anywhere |
| Voice: DRED in place of Codec 2 (0.13) | Built and tested on a computer ([PLAN-dred.md](PLAN-dred.md)); not run on a phone |
| Sound settings as in Codec2 Recorder, Bluetooth and USB microphones, noise sample (0.15) | Page tested against a stub; recording path tested on a computer; not run on a phone |
| Camera frames joined between pictures; smooth enlarging on the screen; no border rounding at 160 x 120 (0.16) | Filter and enlarger tested on a computer; the Android side built, not run on a phone |
| Hold the face still, flat background, Face box (0.17) | Tested on a computer (`tests/hold_test.py`); the Android side built, not run on a phone |
| Sending over a narrow link | Not started |

## What was measured (synthetic clips, AV1 at one quality setting, 320x240)

- More colours cost more: 4 colours about 2.0 kbps, 8 about 2.2 to 2.5, 32 about 2.5 to 2.6. Smoothing strength changed little.
- AV1 needed about 30% fewer bytes than HEVC.
- Full picture every 10 s instead of once in 20 s: 2.63 against 2.46 kbps.
- Clean-up strength: no difference on the clean test clip.
- Ignoring repeating movement removed 78%, 94% and 98% of leaf flicker at the three levels; the walker stayed fully visible. Stream 5.53 to 4.64 kbps at the middle level.
- Outside a face box, half the colours: 2.46 to 2.22 kbps; a quarter: 2.06. With no face in view: 1.98 and 1.24.
- Tried and dropped: drawing the area outside the box in 2x2 or 4x4 blocks. It made the stream bigger (2.84 kbps): staircase edges cost more than smooth ones.

- Fraying borders (seen on the phone: borders ragged until the next new palette). Cause: up to 0.6 each pixel kept its colour until it differed enough from its own past, so pixels along a border switched one by one as exposure drifted. Still scene with drifting exposure and white balance: border length grew to 1.72x of the first picture, 535 pixels changed per picture, 1.45 kbps. With the 0.7 rule (switch only when clearly past the border between the two colours): 1.00x, 66 pixels, 1.39 kbps.
- Ragged borders behind moving things (seen on the phone). Soft-edged moving scene with noise, border length against the ideal (noise-free, every pixel decided fresh): 0.6 rule 1.78x and 3.34 kbps; 0.7 rule 1.22x and 3.17 kbps; 0.7 rule plus rounding 1.03x and 3.10 kbps. Tried and dropped: deciding pixels near movement afresh without hold (1.25x, no gain).
- Colour fit every picture (owner's idea: refit the colours each picture so borders fall as after a reset, keep the shown colour unless it moved past a threshold). Against locked colours with the 0.8 hold rule and rounding, border length was already 0.92 to 1.00x of the ideal and refitting did not improve it. Stream, locked against refit (threshold 16): still scene 1.45 and 1.64 kbps; exposure drift 3.30 and 3.68; soft moving 3.03 and 3.21; real light change 3.33 and 3.32 (3.17 at threshold 4). So on synthetic scenes it only pays when the light really changes. Kept as an option to compare on the phone. 0.10 makes the refit complete on every picture (as the owner asked): still 1.59, drift 3.74, soft moving 3.42, light change 3.43 kbps at threshold 16; borders 0.98 to 1.02x ideal. Without the per-pixel hold it was worse (1.85, 3.90, 3.55, 3.41), so the hold stays on.
- 0.11, the owner's exact idea: a brand-new palette every picture, each new colour shown as the nearest colour of the previous picture if within a threshold. Borders 0.92 to 0.99x ideal. Stream at threshold 16 (and 28): still 1.91 (1.91), drift 3.71 (3.91), soft moving 3.61 (3.45), light change 3.60 (3.51) kbps, against 1.45, 3.30, 3.03, 3.33 with locked colours. A fresh palette lands slightly differently on each noisy picture, which moves borders a little every time.

None of this is measured on real footage yet. Next measurement: the same tests on clips from the phone.

## 0.38: calm points, lip gain without folding (2026-12-18)

3. **Calm points.** `PuppetDraw.calm`: the player has the whole file, so for each recorded picture it compares every point with the middle of the same point one picture before and after (within 400 ms). An offset below 0.4% of the width (0.64 pixels at 160) is taken as tremble and removed; above 1.2% (1.9 pixels) it is a real movement and kept; a straight fall between. The first picture after a key is left alone (the warp's reference).
4. **Lip gain.** A folded triangle (corners the other way round than in the key) shows the key's picture turned inside out. `lipsStrongerSafe` lowers the gain for a picture, by steps of 0.6 towards 1, until no more of the 30 face points' triangles fold than with the points as recorded. Default gain 1.3 (new choice "A little stronger"); 1.6 was the default from 0.29, chosen when the mouth was only drawn lines.

Measured with `tools/layer/Steps.java` and `measure_steps.py` (in `tools/layer/run.sh`): the clip's points quantized as the coder sends them (width/320), every 5th frame (6 a second) and every 15th (2 a second) from frame 30, two-layer warp from the key, against the real person on the key's room. Zig-zag: mean offset of each face point from the middle of its neighbours. Change beyond the real face: how much more the warped face box changes from picture to picture than the real one does.

| 6 a second | zig-zag | folded triangles (42 pictures) | face box | mouth box | change beyond real |
|-|-|-|-|-|-|
| as recorded, gain 1 | 0.62 | 8 | 12.16 | 6.46 | -0.14 |
| calm | 0.43 | 7 | 12.33 | 6.63 | -0.78 |
| gain 1.3 | | 7 | 12.36 | 7.92 | 0.02 |
| gain 1.6 (0.37's default) | | 21 | 12.60 | 8.78 | 0.23 |
| gain 2.4 | | 94 | 13.29 | 9.40 | 0.85 |
| gain 1.6 guarded | | 7 | 12.56 | 8.65 | 0.22 |
| gain 2.4 guarded | | 7 | 12.79 | 8.98 | 0.39 |
| calm, gain 1.3 guarded (0.38's default) | 0.43 | 7 | 12.51 | 7.92 | -0.60 |

At 2 a second calming does little (zig-zag 2.03 to 1.93: at that rate most of the zig-zag is real movement); gain 1.6 folded 5 triangles in 14 pictures, guarded 2 as without gain. The mouth error grows with any gain because the measure compares with the real mouth: the exaggeration is a choice of taste, the guard only removes its breakage.

On the phone: play back a Puppet recording with each Lip movement choice; does the mouth look natural at "A little stronger"? Is the face calmer than in 0.37 when the head is still?

## 0.37: two layers and key pictures when the head turns (2026-12-18)

Where the distortion came from (reading the warp of 0.30 to 0.36): the player could not tell the person from the room, so the movement field moved everything within R1 (10% of the width) of a face or body point fully and stretched the room between R1 and R2 (22%); the Delaunay triangles between the face sides and the shoulders hold the room beside the neck, which bent when the head turned. And a head turned to one side (yaw) can only be squashed by a flat warp of the key's face.

1. **Two layers.** The recorder already had the person mask for the key picture (the cut-out of 0.21); it now sends it right after the KEY as a MASK packet (type 7): a two-colour map coded by the Exact coder, 52 to 70 bytes at 160 x 120. The player fills the room where the person was (`PuppetDraw.fillBackground`: a person pixel takes its square's background colour, squares that are all person take the nearest square's colour; the key's room is a coarse map of keyBlock squares anyway) and draws each pixel from the movement field only if its source is a person pixel; any other pixel is the room at its own place (`warpLayered`). Both layers and the mask move with the camera (0.36). A file without MASK (a key without cut-out, or 0.36's files) plays in one layer as before; players before 0.37 skip the packet.
2. **Key pictures when the head turns.** `PuppetDraw.stretch`: the skull points' (eye corners, brows, nose, chin, face sides) movement left over after the best shift, turn and scale from the key's face points to the present ones, root mean square, divided by the eye distance. On the clip it follows the two-layer warp's face error with correlation 0.92 (head turning to one side 0.88, plain movement 0.59). The recorder makes a key picture when it exceeds 0.10, at least max(2 s, a quarter of "Full picture every") after the last key (setting **Full picture when the head turns**, On by default; the status line counts these keys). The mask for the key comes from the frame after the one that showed the stretch (the mask model runs only for key frames).

Measured with `tools/layer/run.sh` and `tools/layer/keys.py` on the talking-head clip of `tools/mesh` (8 s, MediaPipe face points, pose model's mask and 8 body points, 160 x 120; the key's room reduced to 8 x 8 squares as the phone's key is). Two layers against one, one key, every third frame, against the real frame's person on the key's room:

| region | 0.36 one layer | 0.37 two layers |
|-|-|-|
| face box | 14.1 (worst tenth 32.2) | 13.4 (31.1) |
| person's outline (5 pixels each side) | 19.9 | 14.3 |
| room near the person (up to 20 pixels) | 10.1 | 1.1 |
| whole picture | 8.9 | 4.9 |

(The perfect picture used here has the key's filled room behind the person, which no player can do better than; the room figure measures dragging, not the fill.)

Key rules, 6 pictures a second from frame 30 (after the clip's fade-in), face box error against the real frames:

| rule | key pictures in 6.8 s | face box | worst tenth |
|-|-|-|-|
| one key | 1 | 15.8 | 23.2 |
| every 3 s | 3 | 13.4 | 21.9 |
| stretch > 0.10, 2 s apart | 3 | 11.1 | 18.5 |
| every 2 s | 4 | 12.2 | 21.4 |
| stretch > 0.08, 1 s apart | 4 | 9.2 | 13.2 |

Cost: a key picture with its face picture and mask is roughly 1 kB at 160 x 120 (0.3 to 1.4 kB key, about 330 B face, 50 to 70 B mask), so each extra key adds about 8 kbit; in this clip, where the head turns several times, the default rule adds two in 6.8 s. The setting can be turned off. Not done: smoothing the points in the player (step 3 of the analysis) and the lip gain against the faint trace (step 4).

On the phone: record Puppet, move the head sideways and turn it; on playback the room beside the head and between head and shoulders should stay still and the room should show where the head was. Turn the head to one side and hold it: a new key picture should come within about 2.5 s (status line: "key pictures for a turned head"). Check the file size against Full picture when the head turns Off.

## 0.36: Puppet background with turns and zooms, faint lines (2026-12-18)

Between key pictures the Puppet player moves the key picture's background by the camera movement the sender measured. Until 0.35 that was a shift only (`ShiftEstimator`, 0.29), so when the phone turned or came nearer the background slid wrongly until the next key picture. Now:

- Sender: `ShiftEstimator.estimate` (pure Java, 80 x 60 grey pictures, the person's box left out) first does the old whole-pixel shift search, then tries turns -9 to 9 degrees by 3 and zooms 0.88 to 1.12 by 0.06 within one pixel of the two best shifts (every other pixel, nearest), then refines shift, turn and zoom by halving steps with bilinear reading. A turn or zoom is sent only if it fits clearly better than the best shift (mean difference at most 0.92 of the shift's less 0.3) and than standing still; otherwise the shift as before, or nothing.
- Format: the points' third object has two points: (shift x, shift y) in width/320 units as before, then (turn, zoom - 1) in 1/256 (`PuppetDraw.camToUnits`). File version 7 for Puppet; 0.35 and older Puppet files are refused with a message (the owner's rule: old files need not play).
- Player: `PuppetDraw.move` turns and zooms the key picture about its centre (bilinear; a whole-pixel shift is a plain copy) and `movePoints` carries the key's face and body points with it, so the mesh warp starts from where the face now is. The movement is interpolated between recorded pictures as the shift was.

Measured with `tools/pan/bg/run.sh` (`Follow.java`: key frame every 2 s, 6 pictures a second, no person box, the key moved by the estimate against each later frame, mean |difference| of grey levels at 160 x 120 with an 8 pixel margin):

| clip | not moved | 0.35 shift | 0.36 |
|-|-|-|-|
| made-up turn (`tools/pan/synth.py`) | 17.5 | 16.0 | 2.0 |
| made-up hand-held (turn, zoom, move) | 32.0 | 21.6 | 8.0 |
| made-up pan | 22.3 | 6.6 | 1.9 |
| made-up shake | 5.8 | 1.8 | 0.8 |
| made-up still, still with turn noise | 0.5 | 0.5 | 0.5 |
| phone selfie (person not left out here) | 51.4 | 46.5 | 42.6 |
| tacoma (pan) | 10.3 | 3.3 | 2.7 |
| kirland (still camera, people moving) | 35.9 | 28.5 | 23.3 |

Cost: the camera object took 1.2 to 2.7 bytes a picture in 0.35 and 1.3 to 7.4 in 0.36 (still camera +0.15, made-up hand-held +2.2, phone selfie +4.8; about 40 bytes a picture in all). Time: the estimate takes 6 to 14 ms a picture on this computer (0.35: 3), the picture move 5 ms at 480 x 360; a phone is slower, not measured there. On kirland the estimator chose a turn or zoom in 10 of 22 pictures although the camera stands still (people walking); the mismatch was lower with it, but on the phone look for a background that wobbles while the phone is still.

Lines: a fourth choice of Puppet lines when playing, **Faint trace of mouth and eyes** (`PuppetDraw.lines` 3, `ALPHA_TRACE` 0.2 against 0.62), the default now: the moved picture carries the face since 0.30 and 0.31, the lines only hint at it. Lines are already 1 pixel at 160 x 120; a saved setting on the phone stays until changed.

On the phone: record Puppet while turning the phone slowly and while bringing it nearer; between key pictures the room behind should turn and grow with the camera instead of sliding. Check also that it holds still when the phone is still.

## 0.35: turns, zooms and a second movement (2026-12-18)

Asked for by the owner after 0.34: "Now handle big hand-held moves with rotation."

**What the phone clip showed first** (public selfie clip of `tools/pan`, ORB feature points matched between pictures 1/6 s apart): shifts of up to a third of the picture, zooms of 0.82 to 1.13 (the arm moves in and out) and turns of up to 5 degrees. And a second thing a turn alone would not fix: it is a selfie, and when the phone moves, the person and the room behind them move differently (the camera swings around the person), so one movement for the whole picture can follow only one of them; with 0.34, half the blocks matched nothing.

**In the filter** (`jni/flat.c`):

1. `globalModel`: the whole picture's movement as shift, turn and zoom (`Sim`). On pictures about 40 pixels wide: all plain shifts up to a third of the width, then turns of -9 to 9 degrees by 3 and zooms of 0.88 to 1.12 by 0.06 near the two best shifts (3/8 of a level per step must be won). Refined at full size, one number at a time, steps halved down to half a pixel. The best whole-pixel shift is kept unless the turn or zoom fits better by half a level and a sixteenth (a chance turn of 0.75 degrees beat the true shift on a pan). Standing still unless clearly better (a tenth and a level), a plain shift judged over the middle of the picture as in 0.34 (over the whole picture, chance shifts of a held face got through: `tests/hold_test.py` head box 12698 B against 9352), a turn or zoom over every pixel it keeps in the picture (a turn about the middle hardly moves the middle: a 2 degree turn was refused). Refining also when the small pictures say "still" (a shake of a pixel or two is smaller than their pixel).
2. `warpPrevious`: the previous picture moved by that movement, with the place each pixel came from; the blocks search plain shifts of up to +-6 pixels on it as in 0.34 (same penalties), and the colours are carried through the same places.
3. A second movement: where at least a sixth of the blocks match nothing, `globalModel` again over those blocks alone (a mask), and they may take it (`flat_motion_second`).
4. Unmatched blocks carry their colours by the whole movement instead of keeping them at their place: colours carried from different places by neighbouring blocks left square steps in soft borders (seen on the phone clip); the hold drops a clearly wrong carried colour anyway; with a still camera it is the same as before.

**In the Exact coder** (`jni/flatmove.h`, shared with `tools/pan/pan.c`): a delta starts with a flag byte, then the shift (2 bytes) if any, then turn (1/256 radian) and zoom ((zoom - 1) in 1/512) if any: 1 byte for a still camera, 3 for a pan, 5 for a turn. The moved picture is computed in whole numbers (sine and cosine as short series), so the coder and every player move it alike. The filter's movement since the last picture sent (`flat_motion_since`, `flat_motion_mark`) is the guess; the coder tries it, shifts +-2 around it, its turn and zoom a step either way and none, and of the one with the fewest changed pixels, the guess and none sends whichever codes smallest (the fewest changed pixels cost 8% more on a still camera). File version 6 (`FrvWriter.VERSION_TURNED`); Exact files of older versions are refused with a message.

**Measured.** Made-up camera paths over a still scene (`tools/pan/synth.py`, 160 x 120, now with "turn": turned to and fro by up to 8 degrees, and "hand": turned, nearer and further by up to 10% and moved). "moved": colour changed from the previous picture at the same place of the scene (lower is better). The estimated movement against the truth: picture corners within 1.4 pixels (median 0.5 to 1.0) with turns up to 11 degrees and zooms of 0.91 to 1.09.

| path, pictures a second | 0.33 | 0.34 | 0.35 | no hold |
|-|-|-|-|-|
| turn, 2 | 13.8% | (not measured) | 5.3% | 7.3% |
| hand, 2 | 23.3% | | 7.5% | 12.6% |
| turn, 6 | 8.3% | | 4.1% | 5.9% |
| hand, 6 | 13.6% | | 4.6% | 7.1% |
| fast pan, 2 | 5.2% | 3.7% | 1.4% | 2.5% |
| pan, slow pan, shake, still (2 and 6) | as in "0.34" | | the same as 0.34 (within 0.1) | |

Real clips (`tools/pan/follow.py`): optical flow (OpenCV Farneback) turned out useless as a yardstick on the phone clip: where the camera moved more than a few pixels it reported no movement over half the picture, consistently both ways, which favours keeping colours where they were. Matched feature points (ORB, both ways, ratio test) do not have that fault. Share of point pairs whose colour did not come along (lower is better):

| clip, pictures a second, width | 0.33 | 0.34 | 0.35 | no hold |
|-|-|-|-|-|
| phone selfie, 2, 160 | 52.1% | 52.9% | 52.1% | 49.8% |
| phone selfie, 2, 320 | 46.1% | 46.9% | 40.2% | 49.4% |
| phone selfie, 6, 160 | 50.6% | 49.4% | 45.3% | 49.3% |
| phone selfie, 6, 320 | 34.1% | 32.4% | 31.3% | 34.2% |
| tacoma (small moves), 2, 320 | 15.0% | 13.2% | 12.7% | 16.0% |
| tacoma, 6, 320 | 12.7% | 11.7% | 11.4% | 14.7% |

The phone clip gains less than the made-up paths: its pictures are blurred and change by up to a third between pictures (only about 250 point pairs at 2 a second). Flicker on the still parts of kirland (still camera): the same as 0.34 (`stillpart.py`). `tests/hold_test.py` head box 9383 B (0.34: 9352), x264 8616 (8488), svt 5929 (5883); `tests/motion_test.py` as 0.34.

Exact bytes, 4 s at 160 x 120 (0.34, then 0.35): made-up turn 7204 to 5157 (2/s) and 19869 to 13777 (6/s), hand 7455 to 5731 and 21141 to 14936, phone selfie 5684 to 5443 and 17300 to 16682, tacoma 2809 to 2755, kirland 1936 to 1929 and 2973 to 2951, pan 748 to 701, shake 694 to 647. `tests/ExactTest.java`: a turn of 2 degrees and 1% nearer per picture, 3091 B against 9660 without motion compensation.

Time for the motion search on this computer, per picture (0.34, then 0.35): 160 x 120 2 to 9 ms, 320 x 240 12 to 17 ms, 480 x 360 37 to 28 ms; a phone is slower, not measured there.

**Open:** the phone selfie at 2 pictures a second at 160 wide is no better (the pictures differ too much); more real phone clips are needed. **What to look at on the phone:** record while holding the phone at arm's length and turning it, bringing it nearer and further, and walking; and a selfie while moving the phone: do the colour borders stay on the face and on the room? Record Exact for 30 s while turning the phone and compare the file size with 0.34's (if remembered) or with a still camera.

## 0.34: motion compensation (2026-12-18)

Asked for by the owner after the phone test of 0.33: "When we record and move the camera ... the borders of colors, the edges, fall apart. There exists already a technology to address this in the compression algorithms. The movement of surfaces that itself do not change the shape." That technology is motion compensation; 0.34 uses it in two places.

**In the filter** (`jni/flat.c`, `motionField`, `carry`; on by default, `flat_set_motion`):

1. Light: the previous picture's luma is matched to the present one in mean and spread, so a change of exposure is not read as movement (the kirland clip, whose exposure settles from 196 to 117 in the first second, gave a false shift of (-8, 36) without it).
2. Whole picture: a full search on a copy about 40 pixels wide, range a third of the width, refined at full size and kept only if it beats no shift by a tenth and by one level (otherwise a still scene took chance shifts in 144 of 436 pictures).
3. Blocks: w/20 pixels (at least 6), search +-min(B/2, 6) around the whole picture's shift. A vector other than that shift must fit better by 2 levels plus half a level per pixel it lies from it: with weaker preferences (half a level) blocks followed the sway of a held head and the pictures of `tests/hold_test.py` cost 45% more bytes. A block counts as matched if its difference is at most twice that of the tenth-best block plus 4 levels; a vector of its own is kept only if a matched neighbour agrees within 1 pixel.
4. The hold takes the old colour from where the vector points; an unmatched block keeps the colour at its own place (as before); where the vector points outside the picture the colour is decided fresh. The "Ignore" history moves the same way.

**In the Exact coder** (`jni/exactjni.c`): a DELTA packet starts with a shift (dx, dy, signed bytes) and is coded against the previous labels moved by it (edges repeated). The coder tries the filter's total shift since the last sent picture, +-2 around it, and no shift, and keeps the one with fewest differing labels. File version 5 (`FrvWriter.VERSION_MOVED`); Exact files of older versions are refused with a message (the owner's rule of 2026-12-17: old files need not play). Puppet files are version 5 too; their key pictures are unchanged, so 0.33 Puppet files play, except face album entries (`encodeMapDelta` now writes a 0, 0 shift).

**Measured** (`tools/pan/`: `pan.c` runs the app's filter on a YUV clip; clips from the public aom-test-data, not committed):

Made-up camera paths over a still real scene (`synth.py`; 160 x 120, clean 1, 30 camera frames a second with noise). "moved": pixels whose colour changed from the previous picture at the same place of the scene. "static": pixels visibly different from the filter's picture of the same scene with the camera held still. Lower is better for both; a perfect filter gives 0.

| path, pictures a second | 0.33 moved | 0.33 static | 0.34 moved | 0.34 static | no hold at all: moved, static |
|-|-|-|-|-|-|
| still, 2 | 0.0% | 0.0% | 0.0% | 0.0% | 0.4%, 0.0% |
| slow pan, 2 | 2.9% | 11.4% | 0.2% | 0.3% | 0.8%, 2.0% |
| pan, 2 | 3.0% | 14.2% | 0.2% | 0.4% | 0.9%, 3.3% |
| fast pan, 2 | 5.2% | 9.1% | 3.7% | 4.9% | 2.5%, 5.3% |
| shake, 2 | 3.4% | 13.1% | 0.2% | 10.6% | 1.9%, 10.5% |
| slow pan, 6 | 1.7% | 10.8% | 0.1% | 0.6% | 1.1%, 1.5% |
| pan, 6 | 1.4% | 13.3% | 0.2% | 0.4% | 0.6%, 2.4% |
| fast pan, 6 | 2.7% | 10.6% | 0.4% | 1.0% | 1.4%, 3.7% |
| shake, 6 | 2.0% | 4.9% | 0.3% | 3.0% | 1.3%, 1.5% |

Real clips (`measure.py`, `stillpart.py`): tacoma (small camera movement) stale borders 9.3 to 4.1% at 160 wide, 9.7 to 3.7% at 320; kirland (still camera) flicker on the still parts unchanged (7.20 to 7.44% at 160, 6.02 to 6.02% at 320; at 6 a second 1.49 to 1.59% and 0.64 to 0.64%); the phone selfie clip with big hand-held moves: no gain (stale 7.9 to 8.4%): half or more of the blocks find no match and the shift jumps (0 alternating with +-40 pixels), because turning the phone rotates and tilts the picture, which a shift does not describe.

Exact bytes, 4 s at 160 x 120, 2 pictures a second, key every 20: tacoma 3705 to 2809 (-24%), made-up pan 3513 to 748, made-up shake 1850 to 694, kirland 1886 to 1936 (+2.6%), phone clip 5532 to 5684 (+2.7%). `tests/hold_test.py` (held head, face detector trembling): head box 9352 B against 9226 B with motion off, x264 8488 (was 8539), svt 5883 (was 5844). `tests/motion_test.py` (leaves learned by "Ignore"): level 2 283 pixels (was 268), level 3 93 (was 81).

**Open:** big hand-held moves (a model with rotation and scale, or vectors per block without the preference for one shift, measured on more phone clips); the fast pan at 2 pictures a second (the move between pictures is near the edge of the block search). **What to look at on the phone:** record while panning slowly, while panning fast, and while holding the phone in a shaking hand, with 0.34 and (if still installed) compare with memory of 0.33: do the colour borders stay on the things they belong to? Record Exact for 30 s with a slow pan and compare the file size with a still camera.

## 0.33: a taller face picture (2026-12-17)

Seen in the 0.31 pictures: a straight edge across the forehead. Measured where the face falls in the old canvas over the 240 frames of the clip: brows at row 12 (median), chin at row 71 (68.7 to 76.1) of a 60-row canvas, sides at columns 1.3 and 45.6 of 48. So the face picture also ended under the mouth.

Error in the head outline and FACE packet bytes, mean of the four key frames (`tools/face/edge.py`; same frames and error as "0.31"):

| canvas (width x height, eyes from the top, in ED) | 160 x 120 | 320 x 240 | bytes |
|-|-|-|-|
| 2.4 x 3.0, 1.25 (0.31, 0.32) | 7.28 | 7.10 | 273 |
| the same, edges faded over 4 canvas pixels | 7.57 | 7.34 | 273 |
| the same, edges faded over 10 | 8.32 | 7.91 | 273 |
| 2.4 x 3.6, 1.35 | 6.89 | 6.70 | 287 |
| 2.6 x 4.0, 1.5 | 6.56 | 6.40 | 285 |
| 2.6 x 4.6, 1.8 | 5.90 | 5.88 | 297 |
| 2.8 x 4.6, 1.8 | 5.89 | 5.88 | 298 |
| **3.0 x 5.0, 2.0 (chosen)** | **5.56** | **5.55** | **328** |

No pass rule was set before this measurement; chosen as the lowest error under the 500 byte limit of "0.31", with both straight lines gone in the pictures (looked at in the session, not committed: faces of real people). The extra canvas costs few bytes because outside the head outline it is one colour. Making it takes about 40 ms on a computer (30 before), pasting about 10.

## 0.32: face album (2026-12-17)

Why: a warp cannot make pixels the key picture lacks (teeth, an open mouth, closed eyes). Send each new expression once, and let the points choose which stored face to show.

Pass rule set before measuring: lower error in the mouth and eye boxes than without the album, on the clip of `tools/mesh` (niklas, 8 s) and on a second clip with smaller faces and blinks (thaloundeskmtg), for at most about 500 bytes per 8 s. Tool: `tools/face/AlbumSim.java` (the app's recorder and player on the clip's MediaPipe points and frames, album on and off; properties `chg`, `send`, `start`).

- First version (no light correction): 154 B an entry; mouth error 23.9 to 17.8 and eyes 31.9 to 16.0 on niklas. But the clip starts dark and brightens: the entries mostly carried the change of light, not the expression.
- With a light correction per entry (gain per colour from the face outside the boxes) and an error that ignores the light, from frame 30 on:

| | mouth, off | mouth, on | eyes, off | eyes, on |
|-|-|-|-|-|
| niklas, CHANGE 45 to 0 | 8.0 | 8.2 to 8.6 | 7.9 | 8.1 to 8.3 |
| thaloundeskmtg (face about 27 px) | 9.0 | 11.4 to 11.8 | 9.7 | 10.2 to 10.4 |

At the entries' own frames on and off are about equal; later frames are worse with the album, and it looks slightly mottled. With SEND 3.5 and CHANGE 45: 4 to 5 entries, about 400 to 450 B per 8 s. The expressions on these clips are small (on niklas the mouth opens at most 2.6 px at 160 x 120, no blinks), which is where a warp of the key's face already does well; the album could still help with a wide-open mouth or closed eyes, which these clips do not have. **Result: fails the pass rule; built but off by default.**

Side finding for later: the first version's gain came from the light. A light gain per picture (a few bytes: three gains for the face) could correct a key picture that was taken in other light, without any picture data.

## 0.31: face picture (2026-12-17)

Why: in the key picture the filter's 8 colours are spent on the whole scene, so the face gets one or two flat colours and loses eyes, brows and mouth (seen on the clip at both 160 x 120 and 320 x 240). Recognition lives in the face's shading and its few features, so the face gets its own small picture with its own colours.

Pass rule set before measuring: at most 500 bytes per key picture, and the error in the head outline at least 25% lower than the key picture's, at both picture sizes; then shown to the owner.

Prototype (`tools/face/face.py`), real filter for the key (`KeyDump`), clip of `tools/mesh`, mean absolute error 0 to 255 in the head outline, key frame 43 (frames 100, 150, 200 agree):

| | 160 x 120 | 320 x 240 |
|-|-|-|
| key picture as now (8 colours) | 13.3 | 13.1 |
| face picture ED 16 (38 x 48), K 8 | 9.4, 181 B | 8.5, 187 B |
| face picture ED 20 (48 x 60), K 8 | 9.9, 228 B | 8.7, 243 B |
| face picture ED 20 (48 x 60), K 12 | 9.4, 287 B | 8.2, 297 B |
| face picture ED 24 (58 x 72), K 16 | 9.2, 426 B | 7.7, 422 B |

Chosen: ED 20, K 12 (passes: 280 to 320 bytes, 29 to 45% lower on the four frames). The app's `FacePicture` on the same four frames (`FaceDump`): 247 to 298 bytes, error 12.8 to 7.3 at 160 x 120 and 12.2 to 7.1 at 320 x 240 (42% lower), about 25 ms to make and 3 to 7 ms to paste on a computer. The first prototype's paste mixed the outside colour (black) into the edge and drew a dark line round the face; the app counts only pixels inside the head (tested). Pictures were shown to the owner in the chat, not committed (faces of real people).

## 0.30: triangle mesh warp (2026-12-17)

Why: the thin-plate spline of 0.25 to 0.29 is global and smooth, so it overshoots between points (the dent over the head of 0.26, fixed in 0.27 by limits) and, when the head moves sideways, folds the face. A piecewise-affine mesh (the classic face-morphing method) cannot: inside a triangle a pixel's movement is a mix of its corners', so no pixel moves further than the points, and a point moves only its own triangles. Topology: Delaunay over the present points, rebuilt each picture (always a valid triangulation of the present points, so the inverse mapping needs no fold handling). Points closer than 0.25 pixel (closed lips) are merged. The fade and the limit are kept, on a 4-pixel grid; inside the triangles the movement is exact per pixel (the lips are 2 to 4 pixels at 160 x 120).

Found on the way: the head anchors' affine fit used all 30 face points, so an opening mouth (lower lip and chin down 3 pixels) moved the top of the head by 2.8 pixels; talking made the head bob. Now fitted on `SKULL` (eye corners, brows, nose tip, chin less the mouth opening, face sides): 0.00 pixels above the nose.

Measured with `tools/mesh/run.sh` (public clip niklas_640_480_30 from aom-test-data, first 8 s, MediaPipe face points, scaled to 160 x 120, key = frame 43, every third frame warped, mean absolute error 0 to 255 against the real frame):

| | face box | worst tenth of frames | mouth box | time per warp (computer) |
|-|-|-|-|-|
| key not warped | 18.0 | 42.4 | 12.8 | |
| 0.29 spline | 16.4 | 34.3 | 8.2 | 1.2 ms |
| 0.30 mesh | 16.3 | 34.4 | 8.3 | 0.8 ms |

By pixel error the two are equal, also split by how far the head moved (0 to 4, 4 to 8, over 8 pixels); most of the error is light changing and a person walking behind, which no warp fixes. The difference is in how it looks: with the head moved 11 pixels the spline tears the eye and nose, the mesh moves the face whole, and with small movements the spline bends straight lines of the background. Neither shows teeth or the inside of an open mouth: a warp cannot make pixels the key does not have (the face album, `PLAN-puppet-next.md` 2b). Pictures were shown to the owner in the chat, not committed (faces of real people).

## 0.17: hold the face still (2026-11-17)

**The plan** (from the owner's question: can the face box be smaller, and how else can the picture be made cheaper and stay legible). From stage 6a: bytes go to borders that move; a still area costs almost nothing. In a talking head the thing that moves most is the head's sway, and every pixel it shifts moves the head's outline and the whole background behind it. So: (2) keep the face still in the picture by moving the crop window with the face, and (3) make everything outside a box around the face one flat colour so the moving background costs nothing. Each alone is worse than doing nothing (below); together they are the gain.

Steps and what came of them:

1. **A smaller box.** Done: the box is a setting, Face box: Face only (the face rectangle widened by 15% of its size on every side), Head (40%), Head and shoulders (75%, what 0.15 used).
2. **Measure on a computer before building** (`tests/hold_test.py`, `tests/hold_test.c`). Done, below.
3. **The face detector trembles, so it cannot be followed directly.** Found by measurement: with the detector's centre as it is (3 pixels of noise, which is a guess for a phone), holding the face from it gives none of the gain (13676 bytes against 13746 for doing nothing, exact coder). Following the face by looking at the picture does: `flat_track` matches the brightness inside the face rectangle against the previous camera frame, to a fraction of a pixel, and the detector's smoothed position pulls the window back slowly so errors cannot add up. Done.
4. **The Android side.** Done: `Flat.setHold`, `Flat.track`, the face rectangle from `CameraSource` (unwidened, unsnapped), settings Hold face still (Off) and Face box (Head). Waiting for a face: until the first face is seen the picture is the whole frame, as before.
5. **Phone test** (the list at the top). Open.
6. **After the phone test, depending on it:** make Hold the default; remove the Faces setting; tune the 1.25 zoom, the pull back to the detector (0.02 a frame) and the smoothing (1/2) on real faces; check what happens when the face turns away, nods, or is covered.
7. **Ideas not done** (ROADMAP.md 7.3): store a picture only when the face region changed (the "Still pictures" setting looks at the whole picture); a grey palette; local contrast in the face; sketch mode.

The scene: a made-up talking head (640x480 camera frames at 16 a second, 2 pictures a second kept, 60 pictures = 30 s, 8 colours, 320x240 pictures) in front of a wall with a gradient, a bookshelf of stripes and a window. The head sways by 40 pixels over 4 s with a quicker wobble, the mouth opens and closes at random-looking speed, eyes and mouth are only a little darker than the skin. The face detector's rectangle trembles (centre 3 pixels, size 5%). "Eyes": share of eye pixels shown in another colour than the skin. "Mouth r": correlation between the true mouth opening and the non-skin pixels in the mouth area. "Face sd": how far the face wanders in the picture.

| Option | Exact coder | x264 | svt-av1 | Pixels changed per picture | Eyes | Mouth r | Face sd |
|---|---|---|---|---|---|---|---|
| 0.16, nothing special | 13746 | 9137 | 6461 | 3356 | 75% | 0.98 | 14.9 |
| Faces: rest in half the colours, box 0.75 (0.15) | 17296 | 10116 | 7200 | 6708 | 75% | 0.98 | 14.9 |
| Zoom 1.25, window in the middle | 14673 | 9480 | 7166 | 4595 | 79% | 0.96 | 18.6 |
| Hold from the detector, no flat background | 20601 | 12954 | 9031 | 9330 | 80% | 0.95 | 3.1 |
| Hold from the detector, smoothed, flat background, head | 13912 | 9779 | 6604 | 2709 | 82% | 0.97 | 2.8 |
| Hold from the image, no flat background | 15167 | 11815 | 8254 | 7807 | 84% | 0.97 | 0.7 |
| Hold from the image, flat background, head and shoulders | 13253 | 11351 | 7807 | 4734 | 84% | 0.97 | 0.7 |
| **Hold from the image, flat background, head (the default)** | **9226** | **8539** | **5844** | **1825** | **84%** | **0.97** | **0.7** |
| **Hold from the image, flat background, face only** | **7095** | **6073** | **4574** | **429** | **84%** | **0.97** | **0.7** |
| Hold from the image, quarter of the colours, head | 10083 | 9767 | 6089 | 3163 | 84% | 0.97 | 0.7 |
| Hold from the image, flat background, head, zoom 1.10 | 13596 | 10420 | 6551 | 3197 | 79% | 0.96 | 3.6 |
| Hold from the image, flat background, head, zoom 1.50 | 9444 | 8215 | 5919 | 1338 | 86% | 0.76 | 0.9 |
| Hold from the image, flat background, head, no border rounding | 10263 | 8302 | 5829 | 1845 | 90% | 0.99 | 0.7 |

Against 0.16 (bytes for 30 s): head box 33% fewer with the exact coder, 7% with x264, 10% with svt-av1; face-only box 48%, 34% and 29%. Pixels changed per picture: 46% and 87% fewer.

What this says:

- **Each half alone loses.** Holding the face without a flat background costs 10 to 40% more (the whole background moves in the picture instead); a flat background without holding costs more too (the box jumps with the detector). They work together.
- **The detector is the weak point.** With a perfect detector (no tremble) the same hold gives 8660 exact bytes; with 3 pixels of tremble and following the detector, 13912; with the image-based follower, 9226. At 6 pixels of tremble the image-based follower still gives 9652.
- **Video encoders gain less than the exact coder** (7 to 10% against 33% for the head box), because they already move blocks of the previous picture to follow a moving head; the exact coder of stage 6a does not. So this feature makes the stage 6a prototype competitive with x264 on this scene (9226 against 8539) but not with svt-av1 (5844). Stage 6a's rule (half the bytes on delta pictures) is still not met; D8 is unchanged.
- **Zoom 1.25 is the smallest that works**: the window has to follow a 50-pixel sway. At 1.10 the face escapes the window (face sd 3.6) and the gain is gone. At 1.50 the gain is similar but the mouth is no longer followable (r 0.76, not understood: not looked into).
- **Border rounding costs the held face bytes** (8 to 11%) and buys visibility (eyes 90% against 84%). Not changed: that is for the owner's eyes.
- The flat colour is the middle one of the palette by brightness, the grey of a wall; it hides the edge of the box where it matches the wall.
- Cost: 0.04 ms for one camera frame on a computer (the picture comparison is a plain loop the compiler vectorises); the self-test reports it on the phone.

Limits, plainly: one made-up scene; a made-up detector tremble (3 pixels is a guess, no phone has been measured); the face does not turn, nod, get covered or leave the picture; the image follower can be fooled by a mouth that fills the match area, glasses, a hand across the face (the pull back to the detector limits the damage to a few seconds, but it is not tested); the faces are all one head; real camera noise is partly removed by the camera chip. Everything here is a reason for the phone test, not a reason to doubt the direction.

## 0.16: camera frames joined, smooth enlarging (2026-11-16)

All on a computer, synthetic scenes; `bash tests/run.sh` repeats every figure (`tests/cam_test.py`, `tests/smooth_test.py`). Scene: the self-test scene (a head that sways in front of a wall), 2 pictures a second for 30 s, 8 colours.

**Joining the camera's frames** (`flat_gather` in `jni/flat.c`). The camera gives 16 frames a second here; the last six before each picture are joined with it. The noise limit is measured from the frames themselves (three times the middle difference between them, kept between 6 and 24), so there is nothing to set. "Border" is the length of the borders against the same scene without noise; "face" is how much of the face differs from that ideal.

| Camera noise | Frames | Border | Pixels changed per picture | Face | Bytes, exact coder | x264 | svt-av1 |
|---|---|---|---|---|---|---|---|
| 2.5 (as the self-test) | one kept | 1.06 | 466 | 0.21% | 9202 | 8376 | 6309 |
| | all joined | 1.03 | 466 | 0.21% | 9091 | 8485 | 6054 |
| 8 | one kept | 1.13 | 469 | 0.30% | 9520 | 8619 | 6890 |
| | all joined | 1.09 | 468 | 0.31% | 9333 | 8333 | 6514 |
| 16 | one kept | 1.33 | 554 | 0.55% | 12141 | 10704 | 10484 |
| | all joined | 1.17 | 504 | 1.00% | 10184 | 8991 | 7848 |
| 8, shaken hand | one kept | 1.37 | 869 | 0.88% | 16035 | 9988 | 9157 |
| | all joined | 1.10 | 468 | 0.70% | 9237 | 8629 | 6586 |

- With little noise the gain is small (the filter's smoothing and hold rule already deal with it): borders 3% shorter, bytes within 4% either way.
- With strong noise: borders 12% shorter, 16 to 25% fewer bytes. The price: the moving outline of the head lags by a fraction of a pixel (face 0.55% to 1.00%), because at that noise the limit is as large as the contrast between head and wall.
- A shaken hand (two frames in eight blurred, and in every second picture the frame that would have been kept): the sharper earlier frame is chosen for exactly those pictures; 42% fewer bytes with the exact coder, 14 and 28% with x264 and svt-av1.
- Without noise, joining changes no pixel at all, so movement is not smeared.
- Cost: 1.8 ms on a computer to store a frame. On a phone not measured; the self-test now reports it.
- Limits: the noise is made up and has no pattern, real camera noise is partly removed by the camera chip before the app sees it; the camera's real frame rate in poor light is unknown (the app asks for the lowest range). So the gain on a phone may be nearer the first rows than the last.

**Smooth enlarging on the screen** (`jni/smooth.c`): each output pixel takes the colour that has the most weight in the 4 x 4 source pixels around it (a smooth bell), and within a pixel of a border the two strongest are mixed. No new colours appear, and a line one source pixel wide survives. Truth: the scene without noise posterized at 640 x 480. "Face": pixels in the skin colour in one picture but not the other, as a share of the truth's.

| Picture, enlarged to 640 x 480 | Face, as blocks | Face, smooth | Bytes for 30 s, exact coder | x264 | svt-av1 |
|---|---|---|---|---|---|
| 160 x 120, borders as they fall (what 0.16 records) | 3.31% | 2.63% | 4081 | 3965 | 3433 |
| the same after H.264 (x264 step 40) | 5.69% | 4.78% | | | |
| the same after AV1 (svt-av1 step 45) | 4.20% | 3.34% | | | |
| 160 x 120, borders rounded (what 0.15 recorded) | 5.33% | 4.83% | 3383 | 3968 | 3491 |
| 320 x 240, borders as they fall | 1.72% | 1.46% | 10074 | 8259 | 5852 |
| 320 x 240, borders rounded (the default) | 1.83% | 1.53% | 9057 | 8408 | 6205 |

- Smooth is nearer the truth in every row, by 9 to 21%. The numbers understate what the eye sees: a staircase and a smooth line differ by few pixels.
- Rounding at 160 x 120 nearly doubles the face error, because its 5 x 5 window is wider than an eye. 0.16 leaves it out below 150 pixels on the short side (`MainActivity.roundFor`). At 320 x 240 rounding costs the face little; it saves 10% with the exact coder but costs 2 to 6% with the video encoders, so the earlier case for it (shorter borders on a soft moving scene) is weaker than it looked. The default is not changed without the phone.
- 160 x 120 needs 0.45 times the bytes of 320 x 240 with the exact coder, 0.47 with x264 and 0.55 with svt-av1.
- Cost: 20 ms on a computer to enlarge 320 x 240 four times. On a phone not measured; the self-test now reports it. It runs once per picture shown, not per camera frame.

**Tried and dropped: faces first.** Pixels inside the camera's face box counted 4 or 8 times when the palette is chosen. On a scene made for it (strong wall gradient, face little brighter than the wall, eyes 32 levels darker than the skin; 4, 6 and 8 colours) the share of eye and mouth pixels shown apart from the skin stayed at 80 to 93% with and without it. The box the camera gives is head and shoulders, and about half of it is wall. Not built in.

## Stage 6a: a coder made for flat pictures, measured (2026-11-16)

Question (ROADMAP.md 7.4, decision D8): would a small coder made for posterized pictures need clearly fewer bytes than the phone's video encoder? Rule set before measuring: build it only if it makes about half the bytes, or fewer, on both full and delta pictures across the clips.

What was done, all on a computer (`bash tools/coder/run.sh` repeats it in about two minutes; full tables in `tools/coder/results.md`):

- Scenes, each through the real filter (`jni/flat.c`), 320x240, 8 colours: the self-test scene (`PictureTest.scene`, 60 pictures at 2 a second, the app's defaults; the pictures are byte for byte those the self-test gives the encoders on a computer), and the scenes of the existing tests with their own settings: moving shapes and the still scene with camera noise (`tests/flat_test.py`), flickering leaves with a walker (`tests/motion_test.py`) with the repeating-movement filter off and at level 2.
- Prototype, `tools/coder/flatcoder.py` (Python, not in the app). Full picture: the palette, then every pixel predicted from the four neighbours already sent (left, above, above-left, above-right), arithmetic coded with probabilities learned while coding. Delta picture: a change map coded the same way (context: the four neighbours in the map, and whether the pixel sat on a border in the previous picture), then the new colours of the changed pixels. Every picture of every clip decoded to exactly the input.
- Video encoders on the computer, as `tools/bench.py` uses them: x264 veryslow, x265 slow, svt-av1 preset 4, libaom cpu 4, each at three quality steps, a full picture every 10 s as in the app. The table shows the step FlatRaster's earlier measurements used (x264 and x265 40, AV1 45). Bytes are the encoder's packets only.
- "Off": share of pixels whose brightness or colour is more than 10 of 255 away from the posterized picture after decoding. The prototype is exact, so it has none.
- "30 s" is three full pictures plus the delta pictures between them, from the measured means, so clips of other lengths compare.

| Scene | Coder | Bytes per full picture | Bytes per delta picture | 30 s | Pixels off |
|---|---|---|---|---|---|
| Self-test scene: a head that sways in front of a wall, 2 pictures a second | **Prototype** | **290** | **145** | **9.1 kB** | exact |
| | Phone, H.264 software, asked 2 and 5 kbit/s | 900 to 1500 (all phone coders) | about 130 to 160, and 170 to 200 | 11.9 and 14.1 kB | not measured |
| | Phone, HEVC software, asked 2 and 5 kbit/s | | about 180 to 210, and 240 to 270 | 14.7 and 18.2 kB | not measured |
| | Phone, AV1 software, asked 2 and 5 kbit/s | | about 180 to 215, and 235 to 265 | 14.9 and 17.8 kB | not measured |
| | Computer H.264 | 907 | 91 | 7.9 kB | 0.44% |
| | Computer HEVC | 806 | 95 | 7.8 kB | 0.19% |
| | Computer AV1 (svt-av1) | 695 | 73 | 6.2 kB | 0.15% |
| | Computer AV1 (libaom) | 493 | 76 | 5.8 kB | 0.13% |
| Moving shapes on a gradient, 3 pictures a second | **Prototype** | **518** | **175** | **16.7 kB** | exact |
| | Computer H.264 | 696 | 141 | 14.3 kB | 1.03% |
| | Computer HEVC | 419 | 103 | 10.2 kB | 0.87% |
| | Computer AV1 (svt-av1) | 674 | 71 | 8.2 kB | 0.72% |
| | Computer AV1 (libaom) | 540 | 74 | 8.0 kB | 0.75% |
| Still scene with camera noise, 3 pictures a second | **Prototype** | **611** | **1** | **1.9 kB** | exact |
| | Computer H.264 | 828 | 22 | 4.4 kB | 0.47% |
| | Computer HEVC | 464 | 39 | 4.8 kB | 0.39% |
| | Computer AV1 (svt-av1) | 990 | 23 | 5.0 kB | 0.07% |
| | Computer AV1 (libaom) | 718 | 21 | 4.0 kB | 0.03% |
| Flickering leaves and a walker, 2 pictures a second | **Prototype** | **1096** | **828** | **50.5 kB** | exact |
| | Computer H.264 | 838 | 298 | 19.5 kB | 1.82% |
| | Computer HEVC | 1243 | 369 | 24.8 kB | 0.89% |
| | Computer AV1 (svt-av1) | 735 | 341 | 21.6 kB | 0.31% |
| | Computer AV1 (libaom) | 591 | 211 | 13.8 kB | 0.12% |
| The same with the repeating-movement filter at level 2 | **Prototype** | **1406** | **359** | **24.7 kB** | exact |
| | Computer H.264 | 2129 | 196 | 17.6 kB | 2.47% |
| | Computer HEVC | 2536 | 281 | 23.6 kB | 1.26% |
| | Computer AV1 (svt-av1) | 1209 | 271 | 19.1 kB | 0.43% |
| | Computer AV1 (libaom) | 1042 | 244 | 17.0 kB | 0.36% |

The phone rows are from the self-test report of 2026-11-16 (totals, and full pictures of 900 to 1500 bytes). The report did not give the delta size, so it is worked out here as the total less three full pictures, over 57 delta pictures.

What this says:

- **Full pictures: the prototype wins clearly only on the self-test scene** (290 bytes; a third to a fifth of the phone's, 0.3 to 0.6 times the computer encoders'). On the other scenes it is between 0.55 and 1.85 times the size of the computer encoders' full pictures. A patch of fine random texture (the leaves) is as hard for it as for them.
- **Delta pictures: the prototype loses on every scene where something moves**, 1.2 to 3.9 times the bytes of the computer encoders. Against the phone it is level with H.264 at 2 kbit/s asked and 20 to 45% below HEVC and AV1. It wins only when nothing moves (1 byte against 21 to 39).
- **Why.** In the self-test scene all of the 475 pixels that change per picture lie on the borders of the moving person; the wall is perfectly still after the filter. The prototype pays about 2.4 bits for each changed pixel, nearly all of it in the change map (137 of 145 bytes). A video encoder shifts whole blocks of the previous picture (motion prediction) and is allowed to be slightly wrong.
- **30 s of the self-test scene:** 9.1 kB, against 11.9 to 18.2 kB from the phone (23 to 50% less) and 5.8 to 7.9 kB from the computer encoders (15 to 57% more).
- The estimate in ROADMAP.md 7.4 was 0.8 to 1.5 kB for a full picture of 320x240 and tens of bytes for a delta picture of a still scene. Measured: 0.3 to 1.4 kB, and 1 byte. The estimate did not cover delta pictures of a moving scene, and that is where the bytes are.
- The earlier estimate in `tools/bench.py` (index map packed with lzma) is 1.5 to 2.4 times the prototype for full pictures and 2 to 4 times for delta pictures, so the prototype is not a weak one of its kind.

Limits, plainly:

- Every scene is synthetic. Real camera noise that gets through the filter makes borders flicker, and an exact coder must send every flickering pixel, where a lossy encoder may smooth it away. So real footage is likely to be worse for the prototype than this table, not better.
- The comparison is exact against lossy. At the steps in the table the video encoders show 0.03 to 2.5% of the pixels in a visibly different shade. At their finest step measured (0.05% off or less on the self-test scene) H.264 and HEVC need 14 to 16 kB for the self-test scene, more than the prototype, but both AV1 encoders still need less (7.9 and 8.7 kB).
- The computer encoders ran at slow, thorough settings a phone could not use live, and they are not in the app: the app can only use the phone's own encoders unless one is bundled (several MB, speed on a phone unknown). The phone's software encoders made 11.9 to 18.2 kB from the pictures that computer encoders of the same formats code in 5.8 to 7.9 kB, so most of the phone's excess comes from its encoders, not from the formats. The phone's hardware encoders were not tested, and the quality of the phone's output was not measured.
- The phone and the computer ran the same scene code and the same filter; whether their pictures are identical byte for byte was not checked.
- One design was measured, the one in the plan. One other was tried and was no better (each pixel of a delta picture coded with the previous picture's pixel as a fifth neighbour). The border context in the change map was worth 11 to 20% of a delta picture. A delta coder with motion prediction was not designed or measured; it would be a different and larger piece of work than ROADMAP.md 7.4 describes.

**Recommendation for D8 (the owner decides).** By the rule, do not build this coder as FlatRaster's video coder: it does not reach half the bytes on delta pictures on any moving scene, nor on full pictures across the scenes. What the measurement does support is narrower: for a single full picture of a calm scene (the postcard and slideshow of ROADMAP.md 7.6) the full-picture half of the coder is exact at 0.3 to 0.6 kB where the phone made 0.9 to 1.5 kB. Whether that is worth building can be decided when stage 6d comes, after a check on real pictures from the phone.

## Next steps without neural networks

1. Follow the face: crop to head and shoulders. Move the crop in slow steps and only when the face leaves a dead zone, because each move costs a nearly full picture.
2. Send the background rarely and only the moving box often, pasted by the player. Needs the app's own picture packets instead of the phone's video encoder; fits radio best.
3. Classic person detectors for people who don't face the camera: Haar cascades (face, upper body, whole body) and the HOG outline detector. Give a box, not limbs. Run them only where the movement filter saw something unusual. Cost on a phone not measured.
4. Shorter packet headers (12 bytes each now), together with the radio work, with a way to still read old files.
5. Software AV1 through the NDK for phones without an AV1 encoder.
6. Hand shake compensation, so the movement filters also work hand-held.

## For later: neural network solutions

Kept out so far by choice (no AI in the app). Notes for when that changes:

- **Pose estimation, the "puppeteer" stream.** A small model finds the skeleton: about 17 points (MoveNet) or 33 (BlazePose). A similar model gives face points. Send the background once, then only the points; the player draws a stick figure or simple puppet over it. Rough estimate, not measured: 30 to 70 bytes per picture, so a few hundred bit/s at 2 pictures per second, below the voice track.
- What is lost: the real look of the person, clothes, expression, things held in the hands. A still photo now and then can make up for part of it.
- What it needs: a model file of a few megabytes and a runtime library (TensorFlow Lite or MediaPipe, both Apache 2.0) built into this Gradle-free app by hand; a new packet type in .frv for points; a puppet renderer in the player.
- First checks: can the runtime be linked without Gradle; speed and battery on the owner's phone at 1 to 5 pictures per second; how steady the points are in poor light.
- **Person segmentation** (a model that marks which pixels are a person): a cut-out of the person instead of a box, for the same "sharp person, coarse rest" idea.
- **Learned video codecs and face re-animation** (send one photo, then only face points, and redraw the face at the receiver): lowest bitrates known for talking heads, but heavy for a phone and able to invent details that were not there. Only worth a look after the puppet stream.

## Voice track: DRED replaces Codec 2

Built in 0.13, 2026-11-14: [PLAN-dred.md](PLAN-dred.md) has the steps and the results. Codec 2 is out completely; old `.frv` files with Codec 2 voice don't play (owner, 2026-11-14).

## Radio

Detailed plan for a new session: [PLAN-radio.md](PLAN-radio.md). Short version: send `.frv` files first, not live video; FreeDV data modes are the first candidate, HamDRM the second (GPL-3.0). Take the modem library from Codec2 Recorder (`third_party/codec2-1.2`, `fdvflags.sh`, `jni/fdvjni.c`, `Fountain`, `RadioLink`), already built and measured there; it brings back the LGPL licence file. The voice track is now DRED, about 610 bit/s with packet headers.

## Files to keep

`flatraster.keystore` and `signing.env`, in the private `apk-signing-keys` repository, folder `apk-flatraster`. Without them, later versions can't install over the current one.
