#include "OffsetStore.h"
#include <SPIFFS.h>
#include <esp_partition.h>

namespace {
constexpr const char* paths[] = {"/utc-offsets-a", "/utc-offsets-b"};
constexpr uint32_t magic = 0x315a544f; // Offset record format 1.

struct Record {
    uint32_t magic;
    uint32_t generation;
    SavedOffsets offsets;
    uint32_t checksum;
};

uint32_t checksum(const Record& record)
{
    const auto bytes = reinterpret_cast<const uint8_t*>(&record);
    uint32_t hash = 2166136261u;
    for (size_t i = 0; i < offsetof(Record, checksum); ++i) {
        hash = (hash ^ bytes[i]) * 16777619u;
    }
    return hash;
}

bool readRecord(int slot, Record& record)
{
    File file = SPIFFS.open(paths[slot], FILE_READ);
    return file && file.size() == sizeof(record) &&
           file.read(reinterpret_cast<uint8_t*>(&record), sizeof(record)) == sizeof(record) &&
           record.magic == magic && record.offsets.fromPhone <= 1 &&
           record.checksum == checksum(record);
}

int latestRecord(Record& latest)
{
    const bool haveFirst = readRecord(0, latest);
    Record second{};
    if (readRecord(1, second) &&
        (!haveFirst || static_cast<int32_t>(second.generation - latest.generation) > 0)) {
        latest = second;
        return 1;
    }
    return haveFirst ? 0 : -1;
}

bool partitionIsBlank()
{
    const auto partition = esp_partition_find_first(
        ESP_PARTITION_TYPE_DATA, ESP_PARTITION_SUBTYPE_DATA_SPIFFS, "spiffs");
    if (!partition) return false;
    uint8_t block[256];
    for (size_t offset = 0; offset < partition->size; offset += sizeof(block)) {
        if (esp_partition_read(partition, offset, block, sizeof(block)) != ESP_OK) return false;
        for (auto byte : block) {
            if (byte != 0xff) return false;
        }
    }
    return true;
}
}

bool loadOffsets(SavedOffsets& offsets)
{
    if (!SPIFFS.begin(false)) return false;
    Record latest{};
    const bool found = latestRecord(latest) >= 0;
    SPIFFS.end();
    if (found) offsets = latest.offsets;
    return found;
}

bool saveOffsets(const SavedOffsets& offsets)
{
    if (!SPIFFS.begin(false) && !(partitionIsBlank() && SPIFFS.begin(true))) return false;
    Record latest{};
    const int slot = latestRecord(latest);
    if (slot >= 0 && latest.offsets.main == offsets.main &&
        latest.offsets.nycRelative == offsets.nycRelative &&
        latest.offsets.fromPhone == offsets.fromPhone) {
        SPIFFS.end();
        return true;
    }

    // Keep the previous valid record until the new one has been written.
    const int destination = slot == 0 ? 1 : 0;
    Record next{magic, slot < 0 ? 0u : latest.generation + 1, offsets, 0};
    next.checksum = checksum(next);
    File file = SPIFFS.open(paths[destination], FILE_WRITE);
    bool saved = file && file.write(reinterpret_cast<const uint8_t*>(&next), sizeof(next)) == sizeof(next);
    file.close();
    Record verified{};
    saved = saved && readRecord(destination, verified) &&
            verified.generation == next.generation && verified.checksum == next.checksum;
    SPIFFS.end();
    return saved;
}
