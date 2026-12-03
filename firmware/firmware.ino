/*
#include <BLE.h>
#include <DSEG7_Classic_Bold_53.h>
#include <Display.h>
#include <Watchy.h>
#include <WatchyRTC.h>
#include <bma.h>
#include <bma4.h>
#include <bma423.h>
#include <bma4_defs.h>
*/
/* #include <config.h> */
#include "Watchy_7_SEG.h"
#include "settings.h"

Watchy7SEG watchy(settings);

void setup(){
  Serial.begin(115200);
  if (esp_sleep_get_wakeup_cause() == ESP_SLEEP_WAKEUP_UNDEFINED) {
    watchy.restoreOffsets();
  }
  watchy.init();
}

void loop(){}



