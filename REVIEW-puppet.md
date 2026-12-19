# Puppet: systematic review (2026-12-19, at 0.44)

**Added at 0.46:** back to the first idea, ink and watercolour. The owner, shown sketches drawn from their own recordings with nothing new sent: "They read as me." Sketch is now Puppet's default: the player draws, it does not warp; the sender drops the key's detail and the face picture. Measured bytes with the voice: 3.1 to 4.4 kbit/s against 7.0 to 10.5 on the same five recordings; of the picture's 2.3 to 3.2 kbit/s the face points are now about half, so M2 (points) is the next lever, then the outline at a lower resolution.

**Added at 0.45:** the key picture sent the head at full detail and the face picture was then pasted over it, so at 360 x 480 about a third of every key was sent twice. 0.45 leaves out what the face picture covers (measured on the owner's recordings: keys 29 to 34% smaller at 360 x 480, 27% at 160 x 120; `tools/body/`). Coding the body coarser on its own saves only 15 to 30% even at its most extreme, and failed the rule set beforehand (PLAN.md).

The owner's goals: low bit rate (short wave later), not too spooky, a recognisable face, a speaking face, recognisable shapes, variable
resolution, vector-like lines (ink, or iso lines on a map) and a watercolour wash in few colours. This file checks every part against them,
says what is measured, what was seen on the phone and what is only computer-tested, and what to do next. Measurements and history: `PLAN.md`.

## 1. Where the bytes go

From the owner's recordings (`tools/lips/Lips.java` packet sizes):

| Part | 160 x 120, 22 s (0.42, 16:22) | 360 x 480, 14 s (0.43, 19:22) |
|---|---|---|
| Key pictures (person as seen, room as 20 x 15 squares) | 1226 bit/s (24%) | 5912 bit/s (57%) |
| Points (30 face, 8 body, camera move), every picture | 1407 bit/s (28%) | 1671 bit/s (16%) |
| Voice (DRED) | 1125 bit/s (22%) | 971 bit/s (9%) |
| Face picture (one per key) | 756 bit/s (15%) | 996 bit/s (10%) |
| Person mask (one per key) | 133 bit/s (3%) | 424 bit/s (4%) |
| Mouth between pictures | 16 bit/s | 0 (broken, see 2.7) |
| Room lines | not yet | 89 bit/s |
| **Total** | **5.08 kbit/s** | **10.45 kbit/s** |

Two big levers follow from this. (1) **The key picture's cost follows the picture size**, not what the eye needs: at 360 x 480 it is more
than half the stream, mostly a posterized face at 80 to 105 pixels between the eyes. Variable resolution (section 4) is aimed at this.
(2) **The points are the largest steady cost at 160 x 120**, about 38 bytes a picture, more than the voice; the detector's tremble is coded
too, because points are only calmed in the player (section 2.5).

## 2. The parts, one by one

Verdicts: **keep** (works, earns its bytes), **fix** (works, a known flaw), **measure** (an open question with a test planned), **removed**.

| # | Part | Since | Evidence | Verdict |
|---|---|---|---|---|
| 2.1 | Posterize filter (`jni/flat.c`), feeds the key picture | 0.16 to 0.42 | Owner on 0.42: "colour areas follow and fall apart much less" | keep |
| 2.2 | Key picture: person as seen, room as coarse squares (`Exact.encodeMasked`) | 0.19 | Measured smaller than a full key; phone use since 0.20 | keep; its resolution should follow the face, not the picture size (4) |
| 2.3 | Person mask, two layers (person moved by the points, room only by the camera) | 0.37 | Computer-measured less distortion; no phone complaint since | keep; coded at full picture size (424 bit/s at 360 x 480): shrink with 4 |
| 2.4 | Face picture: the face in a fixed canvas, 20 px between the eyes, 12 colours | 0.31, 0.33 | Face error 42% lower at 160 x 120 (measured). At 360 x 480 it is enlarged about 5 times and looks soft (owner's recordings, 0.43) | fix: the centre of variable resolution (4) |
| 2.5 | Points: 30 face, 8 body, camera move; arithmetic-coded residuals | 0.21 to 0.36 | 27 to 38 B a picture; tremble coded | measure: calm the non-lip points before coding, coarser body points (M2) |
| 2.6 | Picture timing: frames at mid-exposure, pictures at a steady rate, player clocked by the sound | 0.40, 0.41 | Phone: lips in step with the voice, 0 to -40 ms | keep |
| 2.7 | Mouth between pictures (16 bit/s) | 0.42 | Worked on the phone in 0.42 (22 samples); 0.42.1 and 0.43 sent none: its own face model failed silently | fix in 0.43.1 (fallback and status); confirm on the phone |
| 2.8 | Full picture when the head turns, or (0.43.1) comes 1.2 times closer or further | 0.37, 0.43.1 | The owner's 19:17 file: face 1.49 times larger for 3.5 s, pointed head | keep; confirm on the phone |
| 2.9 | Room lines: edges of the room, sent once, then only the change | 0.43, 0.43.1 | Measured by a rule set beforehand (passed 4 of 5 clips); not visible on the phone in 0.43 (dim room, coarse map), fixed in 0.43.1 | keep; confirm on the phone |
| 2.10 | Player: triangle mesh warp, head limits | 0.27, 0.30 | Better than the spline (measured); distorts on big moves, now limited by 2.8 | keep |
| 2.11 | Player: background follows the camera; cross-fade between keys; 25 frames a second between pictures | 0.29, 0.35, 0.36 | Phone use; no complaints | keep |
| 2.12 | Player: calm points (not the lips), lips 1.3 times stronger with a fold guard | 0.38, 0.38.1 | Phone: lips move again after 0.38.1 | keep |
| 2.13 | Player: puppet lines over the face (faint trace by default) | 0.28, 0.36 | Not asked about since 0.36 | ask: lines on a face can look spooky; is "None" the better default? |
| 2.14 | Face album: a face picture for each new expression | 0.32 | No gain measured on two clips; off by default since | **removed in 0.44** (class, player code, setting, tests, tool; about 250 lines) |
| 2.15 | "Still pictures: skip" in Puppet | 0.17 | A skipped picture also skipped its points: the lips would freeze when the colours barely change | **removed for Puppet in 0.44** (the setting acts only on the other formats) |
| 2.16 | Filter settings with no effect in Puppet (still, repeating movement, hold face, faces, new colours, previous colour) | various | Do nothing for Puppet's key-only use | **hidden when Puppet is chosen** (0.44); "faces" was still in force while hidden and showed as a big rectangle: **off in Puppet in 0.45** |

Code: no method is left unused (checked by a scan); what made the code heavy was features, not dead code. The other video formats (H.264,
HEVC, AV1, Exact) share the filter and the screen; whether to keep them is the owner's decision. Puppet is the low bit rate path.

## 3. The compression ideas, one by one

| Idea | Status | Verdict |
|---|---|---|
| Whole frame as edges plus colour (the edge codec, `PLAN-edge.md`) | Measured; failed its rule (gate G1) | dropped as a video coder; its edge part lives on as room lines |
| Exact posterized coder (stage 6a) | Built | the base of every key picture |
| Motion-compensated deltas (shift, turn, zoom) | Built (0.34, 0.35) | used by Exact video and by the room lines' change |
| Puppet: points move a key picture | Built (0.19 on) | the core of the low bit rate path |
| Spline warp, then triangle mesh | Mesh measured better (0.30) | mesh |
| Face picture | Measured (0.31) | keep; to grow into the variable resolution face |
| Face album (expression patches) | Measured no gain (0.32) | removed |
| Vector shapes for the background (traced colour polygons) | Not built; 300 to 900 B guessed | superseded by room lines plus the coarse wash |
| Vector face (cartoon shapes driven by points) | Not built | rejected: invents a face, more spooky, less recognisable |
| Ink lines for the room (edges, kept between keys) | Measured, built (0.43) | keep |
| Watercolour wash: few colours, smooth borders, no detail | The room's coarse squares drawn smooth (0.19 on) | keep; with lines on top, the wash can be even coarser (fewer colours): part of M1 |
| Iso lines (lines of equal brightness, like a map) on the face | Not built | open: could show the face's shading as a few smooth lines at very few bytes. Tried after M1 if the face picture at a fixed size is not enough |
| Variable resolution: face fixed in pixels between the eyes, body half, room coarse | Proposed | **M1** |
| Colour refresh against what the player shows, only where it drifted | Proposed | **M1** |
| Calmer, coarser points | Proposed | **M2** |
| Sending over the radio link (fountain code over FreeDV data modes) | Planned (`PLAN-radio.md`) | after M1 and M2, when the stream's size is settled |

## 4. Goals against the present state

| Goal | Today | Gap | Next |
|---|---|---|---|
| Low bit rate | 5 kbit/s at 160 x 120, 10 at 360 x 480 | cost follows picture size; points large | M1, M2 |
| Not too spooky | Warp limited; size keys (0.43.1) | puppet lines on the face; big moves | ask about 2.13; phone check of 0.43.1 |
| Recognisable face | Face picture at 20 px between the eyes | soft when enlarged; drifts until the next key | M1 |
| Speaking face | Lips in step (0.40), mouth between pictures (0.42), stronger lips | mouth track broken since 0.42.1 | phone check of 0.43.1 |
| Recognisable shapes | Room lines over the wash (0.43) | not yet seen on the phone | phone check of 0.43.1 |
| Variable resolution | Person sharp, room coarse | not tied to the face | M1 |
| Ink or iso lines | Ink for the room | none for the face | after M1 |
| Watercolour, few colours | Room squares drawn smooth | could use fewer colours under the lines | M1 |

## 5. The next measurements (rules to be written into `PLAN.md` before measuring)

- **M1, variable resolution and refresh.** Face canvas at 20, 28 and 36 pixels between the eyes; body and hair at half the face's scale;
  room as now, with lines. Refresh: none, every 2 s, every 1 s, and only where the drift passes a threshold, sent as a change against what
  the player shows. Measure bytes a second and the face's error against the camera over time, on the talking-head clips and on longer
  recordings from the owner (30 to 60 s). Decided by a rule set before measuring.
- **M2, points.** Re-code the points of the owner's recordings with the non-lip points calmed before coding (as the player already does)
  and the body points coarser; bytes against today, and the points' error. Lips and lids are never calmed (0.38.1).
