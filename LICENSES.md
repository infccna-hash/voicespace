# Licences of bundled content

## Sound effects and background beds

All files in `app/src/main/assets/sounds/` are **original works created for VoiceSpace**.
They are synthesised from scratch by [`tools/generate_sounds.py`](tools/generate_sounds.py)
(sine waves, filtered noise and envelopes). No third-party recordings or samples are used,
so there is nothing to attribute and they can be used commercially. Run the script to
regenerate them byte-for-byte (fixed random seed).

| File | Kind | Source |
|---|---|---|
| `applause.flac` | effect | original, synthesised (`applause()`) |
| `ding.flac` | effect | original, synthesised (`ding()`) |
| `drum_roll.flac` | effect | original, synthesised (`drum_roll()`) |
| `rimshot.flac` | effect | original, synthesised (`rimshot()`) |
| `whoosh.flac` | effect | original, synthesised (`whoosh()`) |
| `boing.flac` | effect | original, synthesised (`boing()`) |
| `tada.flac` | effect | original, synthesised (`tada()`) |
| `soft_pads.flac` | background bed (loop) | original, synthesised (`soft_pads()`) |
| `lofi_beat.flac` | background bed (loop) | original, synthesised (`lofi_beat()`) |
| `rain.flac` | background bed (loop) | original, synthesised (`rain()`) |
| `portal.flac` | sound effect | original, synthesised (`portal()`) |
| `laser.flac` | sound effect | original, synthesised (`laser()`) |
| `sparkle.flac` | sound effect | original, synthesised (`sparkle()`) |
| `riser.flac` | sound effect | original, synthesised (`riser()`) |
| `impact.flac` | sound effect | original, synthesised (`impact()`) |
| `deep_space_drone.flac` | background bed (loop) | original, synthesised (`deep_space_drone()`) |
| `nebula_pads.flac` | background bed (loop) | original, synthesised (`nebula_pads()`) |
| `ocean_waves.flac` | background bed (loop) | original, synthesised (`ocean_waves()`) |
| `night_forest.flac` | background bed (loop) | original, synthesised (`night_forest()`) |
| `wind.flac` | background bed (loop) | original, synthesised (`wind()`) |
| `synthwave.flac` | background bed (loop) | original, synthesised (`synthwave()`) |
| `heartbeat.flac` | background bed (loop) | original, synthesised (`heartbeat()`) |
| `airhorn.flac` | sound effect | original, synthesised (`airhorn()`) |
| `cafe.flac` | ambience (loop) | original, synthesised (`cafe()`) |
| `city.flac` | ambience (loop) | original, synthesised (`city()`) |
| `fireplace.flac` | ambience (loop) | original, synthesised (`fireplace()`) |
| `space_hum.flac` | ambience (loop) | original, synthesised (`space_hum()`) |

Sounds people upload from their own phone are their responsibility: the app asks them to confirm
they have the right to use them (see the upload screen).

When adding a sound from elsewhere, it must be CC0 or licensed for commercial use. Add a row
with its source URL, author and licence.

## Fonts

Bundled in `app/src/main/res/font/`, both under the SIL Open Font License 1.1 (free for
commercial use; licence texts in `licenses/`):

- **Unbounded** (headings): Copyright 2022 The Unbounded Project Authors.
- **Inter** (body text): Copyright 2020 The Inter Project Authors.

## Logo, app icon and community sigils

Original artwork made for VoiceSpace (drawn in code and vector XML).

## Audio processing

The voice clean-up and effects (`app/src/main/java/app/voicespace/audio/dsp/`) are written for
this project in Kotlin. No GPL/LGPL code (e.g. TarsosDSP, SoundTouch) is included. The
K-weighting filter coefficients come from the public ITU-R BS.1770-4 recommendation.

## Libraries

Third-party libraries (AndroidX, Media3, Supabase-kt, Ktor, Coil, Hilt, kotlinx) are
Apache 2.0 licensed. Google Play's "open source licences" screen can be added in phase 8.
