#include "Companion.h"
#include <config.h>
#include <Arduino.h>
#include <BLE2902.h>
#include <BLEDevice.h>
#include <BLEServer.h>
#include <freertos/queue.h>
#include <lwip/def.h>

namespace {
constexpr char serviceId[] = "878c3100-6217-42cb-a03e-e1c491080020";
constexpr char eventsId[] = "878c3101-6217-42cb-a03e-e1c491080020";
constexpr char inboxId[] = "878c3102-6217-42cb-a03e-e1c491080020";
enum Kind { subscribed, message, clockUpdate, weatherUpdate, disconnected };
struct Event {
    Kind kind;
    uint8_t id[4];
    char text[17];
    CompanionTime time;
    CompanionWeather weather;
    uint32_t receivedAt;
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
class Clock : public BLECharacteristicCallbacks {
    void onWrite(BLECharacteristic* characteristic) override {
        auto data = characteristic->getValue();
        uint32_t fields[3];
        if (data.size() != sizeof(fields)) return;
        memcpy(fields, data.data(), sizeof(fields));
        Event event{clockUpdate};
        event.time.utc = ntohl(fields[0]);
        event.time.localOffset = static_cast<int32_t>(ntohl(fields[1]));
        event.time.nycOffset = static_cast<int32_t>(ntohl(fields[2]));
        if (event.time.utc < 946771200 || event.time.utc >= 4102358400UL ||
            event.time.localOffset < -50400 || event.time.localOffset > 50400 ||
            event.time.nycOffset < -50400 || event.time.nycOffset > 50400) return;
        event.receivedAt = millis();
        xQueueSend(events, &event, 0);
    }
};

class Weather : public BLECharacteristicCallbacks {
    void onWrite(BLECharacteristic* characteristic) override {
        auto data = characteristic->getValue();
        if (data.size() != 7) return;
        uint32_t utc;
        uint16_t condition;
        memcpy(&utc, data.data(), sizeof(utc));
        memcpy(&condition, data.data() + 4, sizeof(condition));
        Event event{weatherUpdate};
        event.weather.utc = ntohl(utc);
        event.weather.condition = ntohs(condition);
        event.weather.temperature = static_cast<int8_t>(data[6]);
        if (!event.weather.utc || event.weather.condition < 200 || event.weather.condition > 804) return;
        xQueueSend(events, &event, 0);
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

CompanionResult receiveCompanionMessage(char (&text)[32], CompanionTime& time, CompanionWeather& weather) {
    pinMode(BACK_BTN_PIN, INPUT);
    if (digitalRead(BACK_BTN_PIN) == HIGH) return CompanionResult::cancelled;
    events = xQueueCreate(5, sizeof(Event));
    if (!events) return CompanionResult::empty;
    static Connection connection;
    static Subscription subscription;
    static Inbox inbox;
    static Clock clock;
    static Weather weatherCallback;
    BLEDevice::init("Watchy Messages");
    auto server = BLEDevice::createServer();
    server->setCallbacks(&connection);
    auto service = server->createService(serviceId);
    auto out = service->createCharacteristic(eventsId, BLECharacteristic::PROPERTY_NOTIFY);
    auto descriptor = new BLE2902();
    descriptor->setCallbacks(&subscription);
    out->addDescriptor(descriptor);
    service->createCharacteristic(inboxId, BLECharacteristic::PROPERTY_WRITE)->setCallbacks(&inbox);
    service->createCharacteristic("878c3103-6217-42cb-a03e-e1c491080020",
                                  BLECharacteristic::PROPERTY_WRITE)->setCallbacks(&clock);
    service->createCharacteristic("878c3104-6217-42cb-a03e-e1c491080020",
                                  BLECharacteristic::PROPERTY_WRITE)->setCallbacks(&weatherCallback);
    service->start();
    BLEDevice::getAdvertising()->addServiceUUID(serviceId);
    BLEDevice::startAdvertising();
    bool ready = false, received = false;
    CompanionResult result = CompanionResult::empty;
    uint32_t start = millis();
    uint32_t clockReceivedAt = start;
    while (millis() - start < 10000) {
        Event event;
        const bool hasEvent = xQueueReceive(events, &event, pdMS_TO_TICKS(25));
        if (digitalRead(BACK_BTN_PIN) == HIGH) {
            result = CompanionResult::cancelled;
            break;
        }
        if (!hasEvent) continue;
        if (event.kind == disconnected) break;
        if (event.kind == subscribed && !ready) {
            ready = true;
            out->setValue("hello");
            out->notify();
        }
        if (event.kind == clockUpdate && ready) {
            time = event.time;
            clockReceivedAt = event.receivedAt;
        }
        if (event.kind == weatherUpdate && ready) weather = event.weather;
        if (event.kind == message && ready && !received) {
            if (!hasLastId || memcmp(lastId, event.id, 4)) {
                strlcpy(text, event.text, sizeof(text));
                memcpy(lastId, event.id, 4);
                hasLastId = true;
                result = CompanionResult::message;
            }
            received = true;
            out->setValue(event.id, 4);
            out->notify();
        }
    }
    BLEDevice::deinit(false);
    vQueueDelete(events);
    if (time.utc) time.utc += (millis() - clockReceivedAt) / 1000;
    return result;
}
