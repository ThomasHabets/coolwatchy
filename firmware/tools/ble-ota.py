#!/usr/bin/env python3
"""Send an ESP32 application image to the legacy Watchy BLE updater via BlueZ."""

import argparse
import contextlib
import re
import sys
import time
from pathlib import Path

import dbus
from dbus.mainloop.glib import DBusGMainLoop
from gi.repository import GLib

BLUEZ = "org.bluez"
ADAPTER = BLUEZ + ".Adapter1"
DEVICE = BLUEZ + ".Device1"
SERVICE = BLUEZ + ".GattService1"
CHARACTERISTIC = BLUEZ + ".GattCharacteristic1"
PROPERTIES = "org.freedesktop.DBus.Properties"
ADVERTISEMENT = "cd77498e-1ac8-48b6-aba8-4161c7342fce"
OTA_SERVICE = "86b12865-4b70-4893-8ce6-9864fc00374d"
OTA_WRITE = "86b12866-4b70-4893-8ce6-9864fc00374d"
PACKET_SIZE = 512
ACK = bytes((1, 2, 3, 4, 5))


def read_image(path):
    image = path.read_bytes()
    if len(image) < 36 or image[0] != 0xE9 or image[12:14] != b"\0\0" or (
        image[32:36] != b"\x32\x54\xcd\xab"
    ):
        raise ValueError("Supply an ESP32 application .ino.bin")
    if len(image) > 0x1E0000:
        raise ValueError("Image exceeds the 1,966,080-byte Minimal SPIFFS slot")
    if len(image) % PACKET_SIZE == 0:
        raise ValueError("Legacy OTA needs a final packet shorter than 512 bytes")
    return image


def wait_for(check, seconds, error, disconnected=lambda: False):
    context = GLib.MainContext.default()
    deadline = time.monotonic() + seconds
    while time.monotonic() < deadline:
        while context.pending():
            context.iteration(False)
        result = check()
        if result:
            return result
        if disconnected():
            raise RuntimeError("Watch disconnected " + error)
        time.sleep(0.02)
    raise RuntimeError("Timed out " + error)


def flash(address, image, adapter_name):
    DBusGMainLoop(set_as_default=True)
    bus = dbus.SystemBus()

    def interface(path, name):
        return dbus.Interface(bus.get_object(BLUEZ, path), name)

    objects = interface("/", "org.freedesktop.DBus.ObjectManager").GetManagedObjects
    adapters = [path for path, props in objects().items()
                if props.get(ADAPTER, {}).get("Powered")
                and (adapter_name is None or path.endswith("/" + adapter_name))]
    if len(adapters) != 1:
        raise RuntimeError("Select one powered BlueZ adapter using --adapter hciN")
    adapter_path = adapters[0]
    adapter = interface(adapter_path, ADAPTER)

    def find_watch():
        for path, obj in objects().items():
            props = obj.get(DEVICE, {})
            if (props.get("Adapter") == adapter_path and props.get("Address") == address
                    and ADVERTISEMENT in props.get("UUIDs", ())):
                return path
        return None

    print(f"Looking for Watchy BLE OTA at {address}", flush=True)
    adapter.SetDiscoveryFilter({"Transport": "le"})
    adapter.StartDiscovery()
    device = None
    try:
        device_path = wait_for(find_watch, 15, "looking for the OTA advertisement")
        device = interface(device_path, DEVICE)
        props = interface(device_path, PROPERTIES)
        print("Connecting while LE discovery is active", flush=True)
        if not props.Get(DEVICE, "Connected"):
            device.Connect(timeout=15)
    except dbus.DBusException as error:
        if device is not None:
            with contextlib.suppress(dbus.DBusException):
                device.Disconnect(timeout=5)
        raise RuntimeError(f"BLE discovery/connect failed: {error}") from error
    finally:
        with contextlib.suppress(dbus.DBusException):
            adapter.StopDiscovery()

    connected = bool(props.Get(DEVICE, "Connected"))

    def disconnected():
        return not connected

    def connection_changed(name, changed, _invalidated):
        nonlocal connected
        if name == DEVICE and "Connected" in changed:
            connected = bool(changed["Connected"])

    receiver = bus.add_signal_receiver(connection_changed, "PropertiesChanged", PROPERTIES,
                                       BLUEZ, device_path)
    try:
        print("Discovering GATT services", flush=True)
        wait_for(lambda: props.Get(DEVICE, "ServicesResolved"), 10,
                 "during GATT discovery", disconnected)

        managed = objects()
        services = {path for path, obj in managed.items()
                    if obj.get(SERVICE, {}).get("UUID") == OTA_SERVICE
                    and obj[SERVICE].get("Device") == device_path}
        characteristic = next((path for path, obj in managed.items()
                               if obj.get(CHARACTERISTIC, {}).get("UUID") == OTA_WRITE
                               and obj[CHARACTERISTIC].get("Service") in services), None)
        if characteristic is None:
            raise RuntimeError("The Watchy OTA write characteristic was not found")

        received = False

        def notification(name, changed, _invalidated):
            nonlocal received
            if name == CHARACTERISTIC and bytes(changed.get("Value", ())) == ACK:
                received = True

        notifications = bus.add_signal_receiver(notification, "PropertiesChanged", PROPERTIES,
                                                BLUEZ, characteristic)
        try:
            writer = interface(characteristic, CHARACTERISTIC)
            writer.StartNotify(timeout=10)
            for offset in range(0, len(image), PACKET_SIZE):
                packet = image[offset:offset + PACKET_SIZE]
                received = False
                try:
                    writer.WriteValue(dbus.ByteArray(packet), {"type": "request"}, timeout=10)
                    wait_for(lambda: received, 8, f"waiting for OTA acknowledgment at byte {offset}",
                             disconnected)
                except dbus.DBusException as error:
                    raise RuntimeError(f"OTA write failed at byte {offset}: {error}") from error
                print(f"\rAcknowledged {offset + len(packet):,}/{len(image):,} bytes", end="", flush=True)
            print("\nAll packets acknowledged. Check the watch for Download completed and Rebooting.",
                  flush=True)
            # The watch's acknowledgment precedes the UI refresh and bootloader restart.
            with contextlib.suppress(RuntimeError):
                wait_for(disconnected, 10, "waiting for the watch to reboot")
        finally:
            notifications.remove()
    finally:
        receiver.remove()
        with contextlib.suppress(dbus.DBusException):
            device.Disconnect(timeout=5)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("address", help="watch Bluetooth MAC address")
    parser.add_argument("image", type=Path, help="ESP32 application .ino.bin")
    parser.add_argument("--adapter", help="BlueZ adapter name, such as hci0")
    args = parser.parse_args()
    address = args.address.upper()
    if not re.fullmatch(r"(?:[0-9A-F]{2}:){5}[0-9A-F]{2}", address):
        parser.error("enter the watch MAC as XX:XX:XX:XX:XX:XX")
    try:
        flash(address, read_image(args.image), args.adapter)
    except (OSError, ValueError, RuntimeError, dbus.DBusException) as error:
        print(f"BLE OTA failed: {error}", file=sys.stderr)
        return 1
    except KeyboardInterrupt:
        return 130
    return 0


if __name__ == "__main__":
    sys.exit(main())
