#ifndef SETTINGS_H
#define SETTINGS_H

#if __has_include("openweather.local.h")
#include "openweather.local.h"
#endif
#ifndef OPENWEATHERMAP_APIKEY
#define OPENWEATHERMAP_APIKEY ""
#endif

// Weather Settings
#define CITY_ID "2643743" // London
// #define CITY_ID "5128581" //New York City https://openweathermap.org/current#cityid
                                                                 // :)
#define OPENWEATHERMAP_URL \
    "http://api.openweathermap.org/data/2.5/weather?id=" // open weather api
#define TEMP_UNIT "metric" // metric = Celsius , imperial = Fahrenheit
#define TEMP_LANG "en"
#define WEATHER_UPDATE_INTERVAL 30 // must be greater than 5, measured in minutes
// NTP Settings
#define NTP_SERVER "pool.ntp.org"
#define GMT_OFFSET_SEC 3600 * 1 // London summer
// New York is UTC -5 EST, -4 EDT, will be overwritten by weather data

watchySettings settings{
    .cityID = CITY_ID,
    .weatherAPIKey = OPENWEATHERMAP_APIKEY,
    .weatherURL = OPENWEATHERMAP_URL,
    .weatherUnit = TEMP_UNIT,
    .weatherLang = TEMP_LANG,
    .weatherUpdateInterval = WEATHER_UPDATE_INTERVAL,
    .ntpServer = NTP_SERVER,
    .gmtOffset = GMT_OFFSET_SEC,
    .vibrateOClock = true,
};

#endif
