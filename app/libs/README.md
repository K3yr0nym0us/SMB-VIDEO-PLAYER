# FFmpeg audio decoder extension

`lib-decoder-ffmpeg-release.aar` is a locally built AndroidX Media3 FFmpeg audio decoder extension used as a fallback when the TV does not expose an AC3/E-AC3 hardware decoder or HDMI passthrough.

## Build contents

- Media3: `1.5.1`
- FFmpeg: `release/6.0`
- Enabled decoders: `ac3`, `eac3`
- ABIs: `armeabi-v7a`, `arm64-v8a`
- Android API level: 24
- NDK: `25.1.8937393`

The extension is enabled with `DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON`, so platform decoders remain preferred and FFmpeg is only used for unsupported audio formats.

## Sources

- Media3 FFmpeg module: https://github.com/androidx/media/tree/1.5.1/libraries/decoder_ffmpeg
- FFmpeg: https://github.com/FFmpeg/FFmpeg/tree/release/6.0

## License

The Media3 wrapper is Apache-2.0. FFmpeg is LGPL-2.1-or-later. If you distribute the app, preserve the corresponding license notices and provide the source/build information required by the LGPL.
