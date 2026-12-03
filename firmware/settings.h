#ifndef SETTINGS_H
#define SETTINGS_H

#if __has_include("openweather.local.h")
#include "openweather.local.h"
#endif
#ifndef OPENWEATHERMAP_APIKEY
#define OPENWEATHERMAP_APIKEY ""
#endif

watchySettings settings{
    // 2643743 London
    // 5128581 New York City
    // 2673722 Stockholm
    // — https://openweathermap.org/current#cityid
    //.cityID = "2673722",
    .cityID = "2643743",

    // TODO: switch API key.
    .weatherAPIKey = OPENWEATHERMAP_APIKEY,
    .weatherURL = "http://api.openweathermap.org/data/2.5/weather?"
                  "id={cityID}&lang={lang}&units={units}&appid={apiKey}",
    .weatherUnit = "metric",
    .weatherLang = "en",

    // must be greater than 5, measured in minutes
    .weatherUpdateInterval = 60,
    .ntpServer = "pool.ntp.org",
    .gmtOffset = 3600 * 2,
    .vibrateOClock = false,
};

#endif
