# coolwatchy

Watchy firmware and an Android companion app, based on the Watchy 7SEG example.

<https://github.com/ThomasHabets/watchy-face>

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
1. Select Tools > Partition Scheme > Huge App for an IDE build. Use the command-line build below for Minimal SPIFFS with link-time optimization.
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

The Makefile records the Git revision for the boot screen. It uses a tag
pointing to HEAD when available, otherwise a short commit hash, with
`dirty` on the next line when the checkout has changes.

The Makefile defaults to Watchy v2.0 with **Minimal SPIFFS** and enables
link-time optimization so the firmware fits either OTA slot. If the watch
currently uses Huge App, upload over USB once to install the new partition
table.

To build or upload with **Huge App**, pass the board override explicitly:

```sh
make -C firmware BOARD=esp32:esp32:watchy:Revision=v20,PartitionScheme=huge_app
make -C firmware upload BOARD=esp32:esp32:watchy:Revision=v20,PartitionScheme=huge_app PORT=/dev/ttyUSB0
```

Huge App gives the firmware one 3 MiB slot. Wireless firmware updates require
a second application slot.

The watch saves received UTC offsets in SPIFFS and skips writes when the
saved settings match. The offsets survive reboot and firmware updates that
preserve the SPIFFS partition. Full-flash erase, filesystem formatting, or
a partition scheme change can remove the saved offsets.

[ide]: https://www.arduino.cc/en/software

https://watchy.sqfmi.com/docs/getting-started/
https://github.com/arduino/arduino-cli

