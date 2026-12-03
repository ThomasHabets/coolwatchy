ARDUINO_CLI ?= arduino-cli
BOARD ?= esp32:esp32:watchy:Revision=v20,PartitionScheme=huge_app
PORT ?= /dev/ttyUSB0
BUILD_DIR ?= $(CURDIR)/build
ESP32_INDEX = https://espressif.github.io/arduino-esp32/package_esp32_index.json

all: compile

setup:
	$(ARDUINO_CLI) core update-index --additional-urls $(ESP32_INDEX)
	$(ARDUINO_CLI) core install esp32:esp32@2.0.17 --additional-urls $(ESP32_INDEX)
	$(ARDUINO_CLI) lib install Watchy@1.4.10
	$(ARDUINO_CLI) lib install DS3232RTC@2.0.1

compile:
	$(ARDUINO_CLI) compile --fqbn "$(BOARD)" --output-dir "$(BUILD_DIR)" "$(CURDIR)"

upload: compile
	$(ARDUINO_CLI) upload --port "$(PORT)" --fqbn "$(BOARD)" --input-dir "$(BUILD_DIR)" "$(CURDIR)"

clean:
	rm -rf -- "$(BUILD_DIR)"

boards:
	$(ARDUINO_CLI) board listall

.PHONY: all setup compile upload clean boards
