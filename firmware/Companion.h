#pragma once
#include <stdint.h>

struct CompanionTime {
    uint32_t utc = 0;
    int32_t localOffset = 0;
    int32_t nycOffset = 0;
};

void receiveCompanionMessage(char (&text)[32], CompanionTime& time);
