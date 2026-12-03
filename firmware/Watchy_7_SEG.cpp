#include "Watchy_7_SEG.h"
#include "Companion.h"
#include "OffsetStore.h"

#if __has_include("BuildVersion.generated.h")
#include "BuildVersion.generated.h"
#else
#define WATCHY_BUILD_VERSION "unknown build"
#define WATCHY_BUILD_DIRTY 0
#endif

#define DARKMODE false

const uint8_t BATTERY_SEGMENT_WIDTH = 7;
const uint8_t BATTERY_SEGMENT_HEIGHT = 11;
const uint8_t BATTERY_SEGMENT_SPACING = 9;
const uint8_t WEATHER_ICON_WIDTH = 48;
const uint8_t WEATHER_ICON_HEIGHT = 32;
constexpr int errmsg_len = 32;
constexpr long seconds_per_day = 24 * 3600L;
RTC_DATA_ATTR char errmsg[errmsg_len] = "";
RTC_DATA_ATTR bool showBootVersion = true;

RTC_DATA_ATTR long main_utc_offset = 0;
constexpr long rio_utc_offset = -3 * 3600L;
RTC_DATA_ATTR long nyc_utc_offset = 0;
extern RTC_DATA_ATTR long gmtOffset;
extern RTC_DATA_ATTR weatherData currentWeather;
RTC_DATA_ATTR CompanionWeather phoneWeather;
RTC_DATA_ATTR bool phoneClockSet = false;

void Watchy7SEG::restoreOffsets()
{
    SavedOffsets offsets{};
    if (loadOffsets(offsets)) {
        main_utc_offset = offsets.main;
        nyc_utc_offset = offsets.nycRelative;
        phoneClockSet = offsets.fromPhone;
    }
}

static void applyOffsets(int32_t main, int32_t nycRelative, bool fromPhone)
{
    gmtOffset = main_utc_offset = main;
    nyc_utc_offset = nycRelative;
    phoneClockSet = fromPhone;
    if (!saveOffsets({main, nycRelative, fromPhone})) {
        Serial.println("UTC offsets could not be saved");
    }
}

// Watchy connectWiFi() doesn't support timeouts.
bool connect_wifi(int ms)
{
    Serial.println("Connecting to wifi");
    if (WiFi.begin() != WL_CONNECT_FAILED &&
        WiFi.waitForConnectResult(ms) == WL_CONNECTED) {
        Serial.println("wifi connected");
        return true;
    }
    Serial.println("wifi connection failed");
    WiFi.mode(WIFI_OFF);
    btStop();
    return false;
}

const char* Watchy7SEG::sync_time()
{
    WiFiUDP udp;
    if (!udp.begin(12345)) {
        return "UDP Begin";
    }
    if (!udp.beginPacket("cement.retrofitta.se", 12312)) {
        return "beginpacket";
    }
    const char request[] = "hello world";
    if (udp.write(reinterpret_cast<const uint8_t*>(request), sizeof(request) - 1) !=
        sizeof(request) - 1) {
        return "short write";
    }
    if (!udp.endPacket()) {
        return "endpacket";
    }

    int packet_size = 0;
    for (int attempt = 0; attempt < 100 && !packet_size; ++attempt) {
        delay(10);
        packet_size = udp.parsePacket();
    }
    if (!packet_size) {
        return "UDP timeout";
    }

    // The reply begins with three signed 32-bit offsets in network byte order.
    uint32_t offsets[3];
    const int bytes_read = udp.read(reinterpret_cast<uint8_t*>(offsets), sizeof(offsets));
    if (bytes_read != static_cast<int>(sizeof(offsets))) {
        return "UDP packet too short";
    }
    udp.stop();

    const auto new_main_offset = static_cast<int32_t>(ntohl(offsets[0]));
    if (!syncNTP(new_main_offset)) {
        return "NTP sync failed";
    }

    applyOffsets(new_main_offset, static_cast<int32_t>(ntohl(offsets[2])), false);
    return nullptr;
}

void Watchy7SEG::do_update()
{
    set_error("Updating...");
    vibMotor(150, 2);
    if (!connect_wifi(5000)) {
        set_error("wifi fail");
        return;
    }

    const char* error = sync_time();
    WiFi.mode(WIFI_OFF);
    btStop();
    if (error) {
        set_error(error);
        return;
    }

    RTC.read(currentTime);
    vibMotor(150, 2);
    set_error("Update done");
}

void Watchy7SEG::set_error(const char* msg)
{
    Serial.println(String("Face message: ") + msg);
    showBootVersion = false;
    strlcpy(errmsg, msg, errmsg_len);
    drawWatchFace();
    display.display(true);
}

void Watchy7SEG::drawWatchFace()
{
    drawWatchFace(true);
}

void Watchy7SEG::drawWatchFace(bool refreshWeather)
{
  gmtOffset = main_utc_offset;
  
    if (!currentTime.Year) {
        RTC.read(currentTime);
    }

    display.fillScreen(DARKMODE ? GxEPD_BLACK : GxEPD_WHITE);
    display.setTextColor(DARKMODE ? GxEPD_WHITE : GxEPD_BLACK);
    drawTime();
    drawDate();
    // drawSteps();
    if (showBootVersion) {
        //display.setFont(nullptr);
        display.setFont(&Seven_Segment10pt7b);
        display.setCursor(0, 168);
        constexpr char version[] = WATCHY_BUILD_VERSION;
        constexpr size_t maxCharacters = 24; // Keep left of the weather icon.
        if (sizeof(version) - 1 > maxCharacters) {
            display.write(reinterpret_cast<const uint8_t*>(version), maxCharacters - 3);
            display.print("...");
        } else {
            display.print(version);
        }
        if (WATCHY_BUILD_DIRTY) {
            display.setCursor(0, 184);
            display.print("dirty");
        }
    } else if (!*errmsg) {
        drawMTV();
    } else {
        drawErrorMessage();
    }

    drawWeather(refreshWeather);
    drawBattery();
    const bool connected = WiFi.status() == WL_CONNECTED;
    // WIFI_CONFIGURED ? wifi : wifioff
    display.drawBitmap(120,
                       77,
                       connected ? wifi : wifioff,
                       26,
                       18,
                       DARKMODE ? GxEPD_WHITE : GxEPD_BLACK);
    if (BLE_CONFIGURED) {
        display.drawBitmap(
            100, 75, bluetooth, 13, 21, DARKMODE ? GxEPD_WHITE : GxEPD_BLACK);
    }
}

void Watchy7SEG::drawTime()
{
    display.setFont(&DSEG7_Classic_Bold_53);
    display.setCursor(5, 53 + 5);
    int displayHour;
    if (HOUR_12_24 == 12) {
        displayHour = ((currentTime.Hour + 11) % 12) + 1;
    } else {
        displayHour = currentTime.Hour;
    }
    if (displayHour < 10) {
        display.print("0");
    }
    display.print(displayHour);
    display.print(":");
    if (currentTime.Minute < 10) {
        display.print("0");
    }
    display.println(currentTime.Minute);
}

void Watchy7SEG::drawDate()
{
    display.setFont(&Seven_Segment10pt7b);

    int16_t x1, y1;
    uint16_t w, h;

    String dayOfWeek = dayStr(currentTime.Wday);
    display.getTextBounds(dayOfWeek, 5, 85, &x1, &y1, &w, &h);
    if (currentTime.Wday == 4) {
        w = w - 5;
    }
    display.setCursor(85 - w, 85);
    display.println(dayOfWeek);

    String month = monthShortStr(currentTime.Month);
    display.getTextBounds(month, 60, 110, &x1, &y1, &w, &h);
    display.setCursor(85 - w, 110);
    display.println(month);

    display.setFont(&DSEG7_Classic_Bold_25);
    display.setCursor(5, 120);
    if (currentTime.Day < 10) {
        display.print("0");
    }
    display.println(currentTime.Day);
    display.setCursor(5, 150);
    display.println(tmYearToCalendar(
        currentTime.Year)); // offset from 1970, since year is stored in uint8_t
}

String double_string(int n)
{
    if (n < 10) {
        return String("0") + n;
    }
    return String(n);
}
void Watchy7SEG::print_time(long offset_seconds)
{
    const long local_seconds =
        currentTime.Hour * 3600L + currentTime.Minute * 60L + currentTime.Second;
    const long shifted_seconds = local_seconds + offset_seconds % seconds_per_day;
    const long time_of_day = (shifted_seconds + seconds_per_day) % seconds_per_day;
    display.print(double_string(time_of_day / 3600));
    display.print(":");
    display.print(double_string(time_of_day / 60 % 60));
}
void Watchy7SEG::drawErrorMessage()
{
    display.setFont(&Seven_Segment10pt7b);
    int16_t x, y;
    uint16_t width, height;
    display.getTextBounds(errmsg, 0, 0, &x, &y, &width, &height);
    if (width > 148) display.setFont(nullptr);
    display.setCursor(0, 175);
    display.println(errmsg);
}
void Watchy7SEG::drawMTV()
{
    // display.setFont(&DSEG7_Classic_Bold_25);
    display.setFont(&Seven_Segment10pt7b);

    display.setCursor(0, 175);
    display.println("RIO");
    display.setCursor(0, 195);
    print_time(rio_utc_offset - main_utc_offset % seconds_per_day);

    display.setCursor(50, 175);
    display.println("NYC");
    display.setCursor(50, 195);
    print_time(nyc_utc_offset);

    display.setCursor(100, 175);
    display.println("UTC");
    display.setCursor(100, 195);
    print_time(-(main_utc_offset % seconds_per_day));
}
void Watchy7SEG::drawSteps()
{
    // reset step counter at midnight
    if (currentTime.Hour == 0 && currentTime.Minute == 0) {
        sensor.resetStepCounter();
    }
    uint32_t stepCount = sensor.getCounter();
    display.drawBitmap(10, 165, steps, 19, 23, DARKMODE ? GxEPD_WHITE : GxEPD_BLACK);
    display.setCursor(35, 190);
    display.println(stepCount);
}
void Watchy7SEG::drawBattery()
{
  //float blow = SRTC.getRTCBattery(true);
  const float VBAT = getBatteryVoltage();
  /*
  float blow = 3.8;
  float size = ((getBatteryVoltage() - blow) / (4.2 - blow)) + 0.34;
  */
  const float min_bat = 3.2;
  const float max_bat = 4.2;
  float size = (VBAT - min_bat) / (max_bat - min_bat); 
  // size should now be a value between 0 (empty) and 1 (full).
  //}
  if (size < 0) {
    size = 0.0;
  }
  if (size > 1) {
    size = 1.0;
  }
  if (false) {
    display.drawBitmap(154, 73, battery, 37, 21, DARKMODE ? GxEPD_WHITE : GxEPD_BLACK);
  }
    display.fillRect(159,
                     78,
                     27,
                     BATTERY_SEGMENT_HEIGHT,
                     DARKMODE ? GxEPD_BLACK : GxEPD_WHITE); // clear battery segments
    int8_t batteryLevel = 0;
    //float VBAT = getBatteryVoltage();
    if (true) {
      display.setFont(&Seven_Segment10pt7b);
      display.setCursor(150, 78);
      display.print(int(100.0 * size));
      display.println("%");
      display.setCursor(150, 95);
      display.print(VBAT);
      display.print("V");
      return;
    }
    if (VBAT > 4.1) {
        batteryLevel = 3;
    } else if (VBAT > 3.95 && VBAT <= 4.1) {
        batteryLevel = 2;
    } else if (VBAT > 3.80 && VBAT <= 3.95) {
        batteryLevel = 1;
    } else if (VBAT <= 3.80) {
        batteryLevel = 0;
    }

    for (int8_t batterySegments = 0; batterySegments < batteryLevel; batterySegments++) {
        display.fillRect(159 + (batterySegments * BATTERY_SEGMENT_SPACING),
                         78,
                         BATTERY_SEGMENT_WIDTH,
                         BATTERY_SEGMENT_HEIGHT,
                         DARKMODE ? GxEPD_WHITE : GxEPD_BLACK);
    }
}

static void waitForDisplayWhileBluetoothActive(const void* argument)
{
    // The stock OTA menu renders status while the BLE connection is active.
    if (btStarted()) {
        delay(1);
    } else {
        WatchyDisplay::busyCallback(argument);
    }
}

void Watchy7SEG::handleButtonPress()
{
    display.epd2.setBusyCallback(waitForDisplayWhileBluetoothActive);
    if (guiState != WATCHFACE_STATE) {
        Serial.println("Not on watchface, ignoring button");
        Watchy::handleButtonPress();
        return;
    }
    const uint64_t wakeupBit = esp_sleep_get_ext1_wakeup_status();
    if (wakeupBit & BACK_BTN_MASK) {
        Serial.println("Button: Back");
        set_error("");
        return;
    }
    if (wakeupBit & UP_BTN_MASK) {
        Serial.println("Button: Up");
        vibMotor(75, 4);
        CompanionTime phoneTime;
        CompanionWeather weather;
        const auto result = receiveCompanionMessage(errmsg, phoneTime, weather);
        showBootVersion = false;
        if (result == CompanionResult::cancelled) {
            strlcpy(errmsg, "<cancelled>", sizeof(errmsg));
        } else if (result == CompanionResult::empty) {
            strlcpy(errmsg, "<no messages>", sizeof(errmsg));
        }
        if (weather.utc) phoneWeather = weather;
        if (phoneTime.utc) {
            breakTime(phoneTime.utc + phoneTime.localOffset, currentTime);
            RTC.set(currentTime);
            applyOffsets(phoneTime.localOffset, phoneTime.nycOffset - phoneTime.localOffset, true);
        }
        drawWatchFace(false);
        display.display(true);
        return;
    }
    if (wakeupBit & DOWN_BTN_MASK) {
      do_update();
        return;
    }
    Serial.println("Other button. Passing along.");
    Watchy::handleButtonPress();
}
void Watchy7SEG::drawWeather(bool refresh)
{
    // TODO: may block for 60s waiting for wifi.
    weatherData currentWeather{};
    tmElements_t local = currentTime;
    const int64_t utc = static_cast<int64_t>(makeTime(local)) - main_utc_offset;
    if (phoneWeather.utc && utc >= phoneWeather.utc - 300 &&
        utc < static_cast<int64_t>(phoneWeather.utc) + 7200) {
        currentWeather.external = true;
        currentWeather.isMetric = true;
        currentWeather.temperature = phoneWeather.temperature;
        currentWeather.weatherConditionCode = phoneWeather.condition;
    } else if (!phoneClockSet && settings.weatherAPIKey.length()) {
        // The library weather fetch can reset the RTC to the weather city time.
        currentWeather = refresh ? getWeatherData() : ::currentWeather;
    }
    gmtOffset = main_utc_offset;
    if (!currentWeather.external || !currentWeather.weatherConditionCode) {
        display.setFont(&Seven_Segment10pt7b);
        display.setCursor(95, 135);
        display.print("No weather");
        return;
    }

    int8_t temperature = currentWeather.temperature;
    int16_t weatherConditionCode = currentWeather.weatherConditionCode;

    display.setFont(&DSEG7_Classic_Regular_39);
    int16_t x1, y1;
    uint16_t w, h;
    display.getTextBounds(String(temperature), 0, 0, &x1, &y1, &w, &h);
    if (159 - w - x1 > 87) {
        display.setCursor(159 - w - x1, 150);
    } else {
        display.setFont(&DSEG7_Classic_Bold_25);
        display.getTextBounds(String(temperature), 0, 0, &x1, &y1, &w, &h);
        display.setCursor(159 - w - x1, 136);
    }
    display.println(temperature);
    display.drawBitmap(165,
                       110,
                       currentWeather.isMetric ? celsius : fahrenheit,
                       26,
                       20,
                       DARKMODE ? GxEPD_WHITE : GxEPD_BLACK);
    const unsigned char* weatherIcon;

    // https://openweathermap.org/weather-conditions
    if (weatherConditionCode > 801) { // Cloudy
        weatherIcon = cloudy;
    } else if (weatherConditionCode == 801) { // Few Clouds
        weatherIcon = cloudsun;
    } else if (weatherConditionCode == 800) { // Clear
        weatherIcon = sunny;
    } else if (weatherConditionCode >= 700) { // Atmosphere
        weatherIcon = atmosphere;
    } else if (weatherConditionCode >= 600) { // Snow
        weatherIcon = snow;
    } else if (weatherConditionCode >= 500) { // Rain
        weatherIcon = rain;
    } else if (weatherConditionCode >= 300) { // Drizzle
        weatherIcon = drizzle;
    } else if (weatherConditionCode >= 200) { // Thunderstorm
        weatherIcon = thunderstorm;
    } else
        return;
    display.drawBitmap(150,
                       163,
                       weatherIcon,
                       WEATHER_ICON_WIDTH,
                       WEATHER_ICON_HEIGHT,
                       DARKMODE ? GxEPD_WHITE : GxEPD_BLACK);
}
