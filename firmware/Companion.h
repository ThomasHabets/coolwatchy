#pragma once
#include <stdint.h>

struct CompanionTime {
    uint32_t utc = 0;
    int32_t localOffset = 0;
    int32_t nycOffset = 0;
};

struct CompanionWeather {
    uint32_t utc = 0;
    int16_t condition = 0;
    int8_t temperature = 0;
};

enum class CompanionResult { message, empty, cancelled };

CompanionResult receiveCompanionMessage(char (&text)[32], CompanionTime& time, CompanionWeather& weather);
