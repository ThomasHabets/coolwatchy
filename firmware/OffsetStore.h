#pragma once
#include <stdint.h>

struct SavedOffsets {
    int32_t main;
    int32_t nycRelative;
    uint32_t fromPhone;
};

bool loadOffsets(SavedOffsets& offsets);
bool saveOffsets(const SavedOffsets& offsets);
