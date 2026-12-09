ARDUINO_CLI ?= arduino-cli
BOARD ?= esp32:esp32:watchy:Revision=v20,PartitionScheme=min_spiffs
PORT ?= /dev/ttyUSB0
BUILD_DIR ?= $(CURDIR)/build
ESP32_INDEX = https://espressif.github.io/arduino-esp32/package_esp32_index.json

LINK_FLAGS = -Wl,--wrap=esp_ota_begin

# The full firmware needs link-time optimization to fit the smaller OTA slots.
ifneq (,$(findstring PartitionScheme=min_spiffs, $(BOARD)))
LINK_FLAGS += -flto
LTO_FLAGS = \
	--build-property compiler.c.extra_flags=-flto \
	--build-property compiler.cpp.extra_flags=-flto \
	--build-property compiler.ar.cmd=xtensa-esp32-elf-gcc-ar
endif

all: compile

setup:
	$(ARDUINO_CLI) core update-index --additional-urls $(ESP32_INDEX)
	$(ARDUINO_CLI) core install esp32:esp32@2.0.17 --additional-urls $(ESP32_INDEX)
	$(ARDUINO_CLI) lib install DS3232RTC@2.0.1
	# To use unpatched watchy firmware, uncomment this line and change the
	# line under `compile`. And you can comment out the WiFiManager too.
	# $(ARDUINO_CLI) lib install Watchy@1.4.10
	$(ARDUINO_CLI) lib install WiFiManager@2.0.17
	$(ARDUINO_CLI) lib install NTPClient@3.2.1
	$(ARDUINO_CLI) lib install Arduino_JSON@0.2.2
	$(ARDUINO_CLI) lib install "Adafruit GFX Library"
	$(ARDUINO_CLI) lib install GxEPD2
	$(ARDUINO_CLI) lib install Rtc_Pcf8563

compile:
	python3 tools/build-version.py "$(BUILD_DIR)/firmware.version"
	# To use stock Watchy firmware, use this build command instead, and see
	# comment under `setup`:
	# $(ARDUINO_CLI) compile --fqbn "$(BOARD)" $(LTO_FLAGS) \
	#	--build-property "compiler.c.elf.extra_flags=$(LINK_FLAGS)" --output-dir "$(BUILD_DIR)" "$(CURDIR)"
	$(ARDUINO_CLI) compile --libraries "$(CURDIR)/libraries" --fqbn "$(BOARD)" $(LTO_FLAGS) \
		--build-property "compiler.c.elf.extra_flags=$(LINK_FLAGS)" --output-dir "$(BUILD_DIR)" "$(CURDIR)"

upload: compile
	$(ARDUINO_CLI) upload --port "$(PORT)" --fqbn "$(BOARD)" --input-dir "$(BUILD_DIR)" "$(CURDIR)"

clean:
	rm -rf -- "$(BUILD_DIR)"

boards:
	$(ARDUINO_CLI) board listall

.PHONY: all setup compile upload clean boards
