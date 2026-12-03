#include "Companion.h"
#include <Arduino.h>
#include <BLE2902.h>
#include <BLEDevice.h>
#include <BLEServer.h>
#include <freertos/queue.h>

namespace {
constexpr char serviceId[] = "878c3100-6217-42cb-a03e-e1c491080020";
constexpr char eventsId[] = "878c3101-6217-42cb-a03e-e1c491080020";
constexpr char inboxId[] = "878c3102-6217-42cb-a03e-e1c491080020";
enum Kind { subscribed, message, disconnected };
struct Event {
    Kind kind;
    uint8_t id[4];
    char text[17];
};
QueueHandle_t events;
RTC_DATA_ATTR uint8_t lastId[4];
RTC_DATA_ATTR bool hasLastId;

class Connection : public BLEServerCallbacks {
    void onDisconnect(BLEServer*) override {
        Event event{disconnected};
        xQueueSend(events, &event, 0);
    }
};
class Subscription : public BLEDescriptorCallbacks {
    void onWrite(BLEDescriptor* descriptor) override {
        if (static_cast<BLE2902*>(descriptor)->getNotifications()) {
            Event event{subscribed};
            xQueueSend(events, &event, 0);
        }
    }
};
class Inbox : public BLECharacteristicCallbacks {
    void onWrite(BLECharacteristic* characteristic) override {
        auto data = characteristic->getValue();
        if (data.size() < 5 || data.size() > 20) return;
        Event event{message};
        memcpy(event.id, data.data(), 4);
        for (size_t i = 4; i < data.size(); ++i) {
            if (data[i] < 32 || data[i] > 126) return;
            event.text[i - 4] = data[i];
        }
        xQueueSend(events, &event, 0);
    }
};
}

bool receiveCompanionMessage(char (&text)[32]) {
    events = xQueueCreate(5, sizeof(Event));
    if (!events) return false;
    static Connection connection;
    static Subscription subscription;
    static Inbox inbox;
    BLEDevice::init("Watchy Messages");
    auto server = BLEDevice::createServer();
    server->setCallbacks(&connection);
    auto service = server->createService(serviceId);
    auto out = service->createCharacteristic(eventsId, BLECharacteristic::PROPERTY_NOTIFY);
    auto descriptor = new BLE2902();
    descriptor->setCallbacks(&subscription);
    out->addDescriptor(descriptor);
    service->createCharacteristic(inboxId, BLECharacteristic::PROPERTY_WRITE)->setCallbacks(&inbox);
    service->start();
    BLEDevice::getAdvertising()->addServiceUUID(serviceId);
    BLEDevice::startAdvertising();
    bool ready = false, received = false;
    uint32_t start = millis();
    while (millis() - start < 10000) {
        Event event;
        if (!xQueueReceive(events, &event, pdMS_TO_TICKS(100))) continue;
        if (event.kind == disconnected) break;
        if (event.kind == subscribed && !ready) {
            ready = true;
            out->setValue("hello");
            out->notify();
        }
        if (event.kind == message && ready && !received) {
            if (!hasLastId || memcmp(lastId, event.id, 4)) {
                strlcpy(text, event.text, sizeof(text));
                memcpy(lastId, event.id, 4);
                hasLastId = true;
            }
            received = true;
            out->setValue(event.id, 4);
            out->notify();
        }
    }
    BLEDevice::deinit(false);
    vQueueDelete(events);
    return received;
}
