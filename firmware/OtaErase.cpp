#include <esp_ota_ops.h>

extern "C" esp_err_t __real_esp_ota_begin(
    const esp_partition_t* partition, size_t imageSize, esp_ota_handle_t* handle);

// Watchy's BLE updater writes in order. Erase each sector as needed so
// receiving the first packet does not trigger a full-slot erase.
extern "C" __attribute__((used, externally_visible, aligned(16), section(".text.watchy_ota_begin"))) esp_err_t __wrap_esp_ota_begin(
    const esp_partition_t* partition, size_t imageSize, esp_ota_handle_t* handle)
{
    if (imageSize == OTA_SIZE_UNKNOWN) {
        imageSize = OTA_WITH_SEQUENTIAL_WRITES;
    }
    return __real_esp_ota_begin(partition, imageSize, handle);
}
