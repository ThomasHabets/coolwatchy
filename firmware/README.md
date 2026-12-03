# OpenWeather build configuration

Create `firmware/openweather.local.h` with your OpenWeather API key:

```cpp
#define OPENWEATHERMAP_APIKEY "YOUR_OPENWEATHER_API_KEY"
```

Git ignores this file. Build the firmware with `make -C firmware` or build the
Android APK with the Gradle wrapper in `app/`. Both builds read the same local
key. The firmware image and APK contain the configured key, so treat those
artifacts accordingly.

Without the local header, builds still succeed and skip OpenWeather requests.
The configured weather city stays in `firmware/settings.h`.
