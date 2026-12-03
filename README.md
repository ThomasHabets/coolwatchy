# Watchy 7SEG habets

Modified version of the example 7SEG.

## Disorganized notes

### Build using IDE

1. apt install python3-serial pip python3-venv 
1. python3 -m venv ~/opt/python3-venv 
1. ~/opt/python3-venv/bin/pip3 install esptool 
1. Download [latest Arduino IDE AppImage][ide] 
1. Set `File->Preferences->Additional Board Managers` to `https://raw.githubusercontent.com/espressif/arduino-esp32/gh-pages/package_esp32_index.json`
1. Open Tools > Board > Boards Manager and install ESP32 platform version 2.0.17
1. Under Sketch > Include Library > Manage Libraries, install Watchy 1.4.10 and its dependencies, then select DS3232RTC 2.0.1.
1. Open `firmware/firmware.ino`
1. Select Tools > Board > ESP32 Arduino > Watchy
1. Select Tools > Board Revision > Watchy v2.0
1. Select Tools > Partition Scheme > Huge App
1. In the top left, click the arrow pointing right (Upload).
1. Wait 100 years.

### Compile on command line

Install Arduino CLI and, on Linux, make sure `python3` can import `serial`
(e.g. install `python3-serial` on Debian). Then run:

```sh
make -C firmware setup
make -C firmware
make -C firmware upload PORT=/dev/ttyUSB0
```

The Makefile defaults to Watchy v2.0 and the Huge App partition scheme.

[ide]: https://www.arduino.cc/en/software

https://watchy.sqfmi.com/docs/getting-started/
https://github.com/arduino/arduino-cli

