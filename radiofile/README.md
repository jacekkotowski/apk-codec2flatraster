# radiofile: any file by voice radio

A small Android library that turns a file of up to 100 kB into sound for any SSB or analog FM voice radio, and back. One way, no answer needed: the file goes out with spare frames, and the receiver has it as soon as enough frames came through, whichever they are. No internet, no server. Used by FlatRaster since 0.60. It depends on nothing outside this folder.

It does **not** work through digital voice modes (DMR, D-STAR, C4FM, FreeDV voice): their coders keep speech and destroy these tones.

## Use in an app

1. Compile `src/pl/radiofile/*.java` with the app, and the native library once per ABI: set `RF` to this folder, source `flags.sh`, then `clang $RFFLAGS -fPIC -shared -Wl,-z,max-page-size=16384 -o libradiofile.so $RFSRCS -lm` (see FlatRaster's `build.sh`).
2. Permission RECORD_AUDIO for receiving; the app asks for it.
3. Then:

```java
RadioPort port = new RadioPort(context, new RadioPort.Listener() {
    public void received(String name, byte[] file) { /* whole and checked; clean the name before using it */ }
    public void ended(String op, boolean done, String error) { }
});
port.send("note.txt", bytes, RadioFile.FAST, 50, false);   // 50% spare frames
port.receive();                                            // all speeds at once, until port.stop()
double s = RadioFile.seconds(RadioFile.FAST, 8, bytes.length, 50);   // on a thread of RadioFile.thread
```

The app keeps its screen on or runs the port in a foreground service: Android silences the microphone of an app that is not in view.

| Class | What it does |
|---|---|
| `RadioPort` | Android: loudspeaker, microphone or cable, progress, stop |
| `RadioFile` | sender and receiver as plain Java, for tests and other uses |
| `Fountain` | spare frames: any k good frames rebuild the file; name and CRC-32 |
| `Modem`, `jni/` | the modems |

## Speeds

| Constant | Modem | Bytes a frame | Bit/s with gaps | Width: 99% of the power | Width at -26 dB |
|---|---|---|---|---|---|
| FAST | this library's own (`jni/fast.c`) | 1213 | 1640 | 2.2 kHz | 2.4 kHz |
| MEDIUM | FreeDV DATAC1 | 510 | 951 | 1.7 kHz | 2.1 kHz |
| ROBUST | FreeDV DATAC3 | 126 | about 300 | 0.7 kHz | 1.0 kHz |
| WEAK | FreeDV DATAC4 | 54 | about 80 | 0.3 kHz | 0.45 kHz |

MEDIUM, ROBUST and WEAK carry the same frames as Codec2 Recorder's Files tab (its Fast, Robust and Very robust): the two understand each other. The receiver listens for all four at once.

How much came through, FAST against MEDIUM (which is FreeDV's DATAC1, the fastest of its standard modes used here), measured on a computer 2026-12-26 through simulated paths, both at the same peak level, 12 frames a run, 6 to 10 runs a line. The dB are the signal against noise in 3 kHz, for MEDIUM:

| Path | dB | MEDIUM | FAST |
|---|---|---|---|
| One table: loudspeaker to microphone | 20, 14 | 100%, 951 bit/s | 100%, 1640 bit/s |
| Two FM handhelds, loudspeaker and microphone at both ends | 30 to 10 | 94 to 100%, 898 to 951 | 100%, 1640 |
| Shortwave with fading | 15, 10 | 100%, 951 | 100%, 1640 |
| Shortwave with fading, 10 to 30 Hz off tune | 9 | 92%, 880 | 100%, 1640 |
| the same | 7 | 88%, 840 | 78%, 1271 |
| the same | 5 | 46%, 436 | 7%, 109 |
| Shortwave with fading, loudspeaker and microphone at both ends | 20 and 15 | 64 and 61%, 608 and 581 | 100%, 1640 |
| the same | 10 | 46%, 436 | 60%, 979 |
| Shortwave with fading, filters of 500 to 2500 or 300 to 2400 Hz at both ends | 10 | 100%, 951 | 100%, 1640 |

So FAST from about 7 dB up, MEDIUM or ROBUST below. 16-QAM at 2720 and 3235 bit/s was tried: good on a cable or one table, 0 to 8% on shortwave at 10 dB and 0 to 7% through two handhelds, so it is not offered. The frames lost are made up by the spare ones.

## On the air

- Amateur bands need a licence, and the call sign must be given: say it by voice before and after. The files are not encrypted and the way they are sent is described here; hiding the meaning of a message is not allowed on amateur bands.
- **FAST is as wide as an SSB voice.** It belongs in the "all modes" parts of the IARU Region 1 band plan (at most 2700 Hz), for example 3600 to 3620, 7053 to 7060, 14101 to 14112, 18111 to 18120, 21110 to 21120 or 28300 to 28320 kHz, which it gives to digital modes up to that width (plan of June 2016, read 2026-12-26: look at the current one); **not** in the 500 Hz parts, and not on 30 m, which is 500 Hz at most throughout. MEDIUM and ROBUST are too wide for those as well; only WEAK fits. The USA allow data up to 2.8 kHz. The band plan is an agreement between amateurs; the law is the country's own.
- The sound has to pass the radio's filter: 400 to 2600 Hz for FAST. A usual SSB filter (300 to 2700) and analog FM (300 to 3000) pass it; with a filter of 500 to 2500 or 300 to 2400 Hz at both ends the files still came through in the simulation (below). Narrower filters were not tried: set the radio to its normal SSB width.
- SSB: set the level with `tone()` so that the ALC hardly moves; speech processor, noise blanker and noise reduction off at both ends.
- PMR446, CB and other licence-free radios have rules of their own on data and on what may be connected; look before use.

## Building and tests

`bash aar.sh` builds `out/radiofile.aar` (classes, the native library for three ABIs, licence) for use in any Android project.

`bash test/run.sh` sends files through simulated rooms, handhelds and shortwave (`test/chan.py`). Nothing here has run on a phone or a real radio yet.

## Licence

`codec2-1.2/` is Codec 2 1.2 by David Rowe and others, LGPL 2.1 (`codec2-1.2/COPYING`), unchanged. `jni/fast.c` builds on it and is under the same licence. The rest may be used under the LGPL 2.1 as well.
