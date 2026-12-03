package se.habets.watchy;

import android.annotation.SuppressLint;
import android.bluetooth.*;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.UUID;

/** One process-wide session shared by the discovery screen and scan receiver. */
@SuppressLint("MissingPermission")
final class WatchSession {
    static final UUID SERVICE = uuid("3100");
    private static final UUID EVENTS = uuid("3101"), INBOX = uuid("3102");
    private static final UUID CCC = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");

    private static UUID uuid(String part) {
        return UUID.fromString("878c" + part + "-6217-42cb-a03e-e1c491080020");
    }

    private static WatchSession instance;
    static WatchSession get(Context context) {
        if (instance == null) instance = new WatchSession(context.getApplicationContext());
        return instance;
    }

    private final Context context;
    private final SharedPreferences prefs;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private BluetoothGatt link;
    private BluetoothGattCharacteristic inbox, clock, weather;
    private boolean weatherReady, weatherStarted, weatherSent;
    private byte[] weatherPacket;
    private boolean clockStarted, clockSent;
    private boolean hello;
    private boolean foreground;

    void setForeground(boolean foreground) {
        this.foreground = foreground;
        sendHead();
    }

    void messageQueued() { sendHead(); }
    private Runnable complete;
    private boolean writePending;

    private WatchSession(Context context) {
        this.context = context;
        prefs = context.getSharedPreferences("messages", Context.MODE_PRIVATE);
    }

    private Outbox queue() { return new Outbox(prefs.getString("queue", "")); }
    private void status(String text) { prefs.edit().putString("status", text).apply(); }

    void open(BluetoothDevice watch, Runnable done) {
        if (link != null) {
            if (done != null) done.run();
            return;
        }
        complete = done;
        status("Connecting");
        link = watch.connectGatt(context, false, callbacks, BluetoothDevice.TRANSPORT_LE);
        if (link == null) { finishSession("Could not connect"); return; }
        BluetoothGatt session = link;
        new Thread(() -> {
            byte[] packet = Weather.fetch();
            handler.post(() -> {
                if (link != session || weatherReady) return;
                weatherReady = true;
                weatherPacket = packet;
                sendHead();
            });
        }, "Watchy weather").start();
        handler.postDelayed(() -> {
            if (link != session || weatherReady) return;
            weatherReady = true;
            sendHead();
        }, 3500);
        handler.postDelayed(() -> { if (link == session) finishSession("Session ended"); }, done == null ? 10000 : 8000);
    }
    private void close() {
        BluetoothGatt old = link;
        link = null; subscribed = false; inbox = null; clock = null; clockStarted = false; clockSent = false; hello = false; writePending = false;
        weather = null; weatherPacket = null;
        weatherReady = false; weatherStarted = false; weatherSent = false;
        if (old != null) { old.disconnect(); old.close(); }
    }
    private void finishSession(String reason) {
        close();
        status(reason + " · Press Up to reconnect");
        Runnable done = complete;
        complete = null;
        if (done != null) done.run();
    }
    private final BluetoothGattCallback callbacks = new BluetoothGattCallback() {
        @Override public void onConnectionStateChange(BluetoothGatt g, int code, int state) {
            handler.post(() -> {
                if (g != link) return;
                if (code != 0 || state == BluetoothProfile.STATE_DISCONNECTED) finishSession("Disconnected");
                else if (state == BluetoothProfile.STATE_CONNECTED && !g.discoverServices())
                    finishSession("Discovery failed");
            });
        }
        @Override public void onServicesDiscovered(BluetoothGatt g, int code) {
            handler.post(() -> {
                if (g != link) return;
                BluetoothGattService service = g.getService(SERVICE);
                if (code != 0 || service == null) { finishSession("Service unavailable"); return; }
                BluetoothGattCharacteristic events = service.getCharacteristic(EVENTS);
                inbox = service.getCharacteristic(INBOX);
                clock = service.getCharacteristic(uuid("3103"));
                weather = service.getCharacteristic(uuid("3104"));
                BluetoothGattDescriptor ccc = events == null ? null : events.getDescriptor(CCC);
                if (inbox == null || ccc == null || !g.setCharacteristicNotification(events,true)) {
                    finishSession("Subscription unavailable"); return;
                }
                ccc.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                if (!g.writeDescriptor(ccc)) finishSession("Subscription failed");
            });
        }
        @Override public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor d, int code) {
            handler.post(() -> {
                if (g != link) return;
                if (code != 0) { finishSession("Subscription failed"); return; }
                subscribed = true;
                sendHead();
            });
        }
        @Override public void onCharacteristicWrite(BluetoothGatt g,BluetoothGattCharacteristic c,int code) {
            handler.post(() -> { if (g != link) return;
                if (code != 0) finishSession("Write failed");
                else if (c == weather) {
                    weatherSent = true;
                    sendHead();
                } else if (c == clock) {
                    clockSent = true;
                    sendHead();
                } });
        }
        @Override public void onCharacteristicChanged(BluetoothGatt g,BluetoothGattCharacteristic c) {
            byte[] value = c.getValue();
            if (value != null) onCharacteristicChanged(g, c, value.clone());
        }
        @Override public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c, byte[] value) {
            if (EVENTS.equals(c.getUuid())) handler.post(() -> { if (g == link) receive(value); });
        }
    };
    private boolean subscribed;
    private void sendHead() {
        if (!subscribed || !hello || writePending) return;
        if (clock != null && !clockSent) {
            if (clockStarted) return;
            clockStarted = true;
            Instant now = Instant.now();
            clock.setValue(ByteBuffer.allocate(12).putInt((int)now.getEpochSecond())
                .putInt(UtcOffsets.seconds(prefs.getString(UtcOffsets.MAIN, ""),
                    ZoneId.systemDefault().getRules().getOffset(now)))
                .putInt(UtcOffsets.seconds(prefs.getString(UtcOffsets.NYC, ""),
                    ZoneId.of("America/New_York").getRules().getOffset(now))).array());
            if (!link.writeCharacteristic(clock)) finishSession("Clock sync failed");
            return;
        }
        if (weather != null && !weatherSent) {
            if (!weatherReady || weatherStarted) return;
            if (weatherPacket != null) {
                weatherStarted = true;
                weather.setValue(weatherPacket);
                if (!link.writeCharacteristic(weather)) finishSession("Weather write failed");
                return;
            }
            weatherSent = true;
        }
        byte[] packet = queue().firstPacket();
        if (packet == null) {
            if (!foreground) finishSession("Synced");
            return;
        }
        writePending = true;
        inbox.setValue(packet);
        inbox.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
        if (!link.writeCharacteristic(inbox)) finishSession("Write failed");
    }
    private void receive(byte[] data) {
        if (Arrays.equals(data, "hello".getBytes(StandardCharsets.US_ASCII))) {
            if (hello) return;
            hello = true;
            WatchNotifications.checkIn(context);
            prefs.edit().putLong("hello", System.currentTimeMillis()).apply();
            status("Received hello"); sendHead();
        } else if (writePending) {
            Outbox before = queue();
            Outbox after = before.acknowledge(data);
            if (after == before) return;
            prefs.edit().putString("queue", after.entries).apply();
            finishSession("Delivered");
        }
    }
}
