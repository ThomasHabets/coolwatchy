#ifndef WATCHY_7_SEG_H
#define WATCHY_7_SEG_H

#include <Watchy.h>

#include "DSEG7_Classic_Bold_25.h"
#include "DSEG7_Classic_Regular_15.h"
#include "DSEG7_Classic_Regular_39.h"
#include "Seven_Segment10pt7b.h"
#include "icons.h"

class Watchy7SEG : public Watchy
{
    using Watchy::Watchy;

public:
    void restoreOffsets();
    void drawWatchFace();
    void drawTime();
    void drawDate();
    void drawSteps();
    void drawWeather(bool refresh = true);
    void drawBattery();
    void drawMTV();

private:
    void drawWatchFace(bool refreshWeather);
    void print_time(long offset_seconds);
    void handleButtonPress() override;

private:
    void drawErrorMessage();
    void set_error(const char* msg);
    void do_update();
    const char* sync_time();

    // String error_message_;
};

#endif
