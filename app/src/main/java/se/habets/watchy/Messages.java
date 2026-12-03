package se.habets.watchy;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.*;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.nio.ByteBuffer;
import java.time.Instant;
import java.time.ZoneId;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.text.DateFormat;

@SuppressLint("MissingPermission") // Scan and connection start only after the runtime grant.
public class Messages extends Activity {
    private static final UUID SERVICE = uuid("3100"), EVENTS = uuid("3101"), INBOX = uuid("3102");
    private static final UUID CCC = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    private static UUID uuid(String part) {
        return UUID.fromString("878c" + part + "-6217-42cb-a03e-e1c491080020");
    }
    private final Handler handler = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private BluetoothAdapter adapter;
    private BluetoothLeScanner scanner;
    private ScanCallback scan;
    private BluetoothGatt link;
    private BluetoothGattCharacteristic inbox, clock, weather;
    private boolean weatherReady, weatherStarted, weatherSent;
    private byte[] weatherPacket;
    private boolean clockStarted, clockSent;
    private boolean visible, hello;
    private boolean writePending;
    private TextView status, count, last;
    private EditText input;
    private Button connect;
    private AlertDialog picker;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("messages", MODE_PRIVATE);
        adapter = getSystemService(BluetoothManager.class).getAdapter();
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(16 * getResources().getDisplayMetrics().density);
        layout.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(pad, pad + insets.getSystemWindowInsetTop(), pad,
                         pad + insets.getSystemWindowInsetBottom());
            return insets;
        });
        setContentView(layout);
        status = label(layout);
        last = label(layout);
        input = new EditText(this);
        input.setSingleLine(true);
        input.setHint("Message (up to 16 characters)");
        layout.addView(input);
        button(layout, "Send").setOnClickListener(v -> enqueue());
        count = label(layout);
        connect = button(layout, "Connect");
        connect.setOnClickListener(v -> {
            if (!permitted()) requestPermissions(permissions(), 1);
            else if (adapter != null && !adapter.isEnabled())
                startActivity(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE));
            else scan();
        });
        refresh();
    }
    private TextView label(LinearLayout layout) {
        TextView view = new TextView(this);
        layout.addView(view);
        return view;
    }
    private Button button(LinearLayout layout, String title) {
        Button view = new Button(this);
        view.setText(title);
        layout.addView(view);
        return view;
    }
    private Outbox queue() { return new Outbox(prefs.getString("queue", "")); }
    private void refresh() {
        count.setText("Queued messages: " + queue().size());
        long time = prefs.getLong("hello", 0);
        last.setText(time == 0 ? "Waiting for first hello" :
            "Last hello: " + DateFormat.getDateTimeInstance().format(new Date(time)));
    }
    private void enqueue() {
        String text = input.getText().toString();
        try {
            prefs.edit().putString("queue", queue().append(text).entries).apply();
        } catch (IllegalArgumentException e) {
            input.setError(e.getMessage());
            return;
        }
        input.setText("");
        refresh();
        if (hello) sendHead();
    }
    private String[] permissions() {
        return Build.VERSION.SDK_INT >= 31 ?
            new String[]{Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT} :
            new String[]{Manifest.permission.ACCESS_FINE_LOCATION};
    }
    private boolean permitted() {
        for (String p : permissions()) if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) return false;
        return true;
    }
    @Override public void onRequestPermissionsResult(int code, String[] names, int[] results) {
        super.onRequestPermissionsResult(code, names, results);
        if (visible) scan();
    }
    @Override protected void onStart() { super.onStart(); visible = true; scan(); }
    @Override protected void onStop() {
        visible = false;
        if (picker != null) picker.dismiss();
        stopScan();
        close();
        super.onStop();
    }
    private void stopScan() {
        if (scanner != null && scan != null && permitted() && adapter.isEnabled()) scanner.stopScan(scan);
        scan = null; scanner = null;
    }
    private void scan() {
        if (!visible || scan != null || link != null) return;
        connect.setEnabled(true);
        if (!permitted()) { status.setText("Tap Connect to allow Bluetooth discovery"); return; }
        if (adapter == null || !adapter.isEnabled()) { status.setText("Bluetooth is off"); return; }
        scanner = adapter.getBluetoothLeScanner();
        if (scanner == null) { status.setText("Bluetooth scanner unavailable"); return; }
        status.setText("Press Up on the watch face");
        scan = new ScanCallback() {
            @Override public void onScanFailed(int error) {
                if (scan != this) return;
                scan = null; status.setText("Scan failed (" + error + "). Tap Connect to retry.");
            }
            @Override public void onScanResult(int type, ScanResult result) {
                if (!visible || scan != this) return;
                BluetoothDevice watch = result.getDevice();
                String address = prefs.getString("watch", "");
                if (!address.isEmpty() && !watch.getAddress().equals(address)) return;
                stopScan();
                if (!address.isEmpty()) { open(watch); return; }
                picker = new AlertDialog.Builder(Messages.this).setTitle("Connect to Watchy?")
                    .setMessage(watch.getAddress()).setNegativeButton("Cancel", null)
                    .setPositiveButton("Connect", (d,w) -> {
                        prefs.edit().putString("watch", watch.getAddress()).apply();
                        open(watch);
                    }).show();
            }
        };
        scanner.startScan(Collections.singletonList(new ScanFilter.Builder()
            .setServiceUuid(new ParcelUuid(SERVICE)).build()), new ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), scan);
    }
    private void open(BluetoothDevice watch) {
        status.setText("Connecting"); connect.setEnabled(false);
        link = watch.connectGatt(this, false, callbacks, BluetoothDevice.TRANSPORT_LE);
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
        handler.postDelayed(() -> { if (link == session && visible) finishSession("Session ended"); }, 10000);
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
        if (visible) { scan(); status.setText(reason + " · Press Up to reconnect"); }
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
            final byte[] data = c.getValue().clone();
            handler.post(() -> { if (g == link) receive(data); });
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
                .putInt(ZoneId.systemDefault().getRules().getOffset(now).getTotalSeconds())
                .putInt(ZoneId.of("America/New_York").getRules().getOffset(now).getTotalSeconds()).array());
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
        if (packet == null) return;
        writePending = true;
        inbox.setValue(packet);
        inbox.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
        if (!link.writeCharacteristic(inbox)) finishSession("Write failed");
    }
    private void receive(byte[] data) {
        if (Arrays.equals(data, "hello".getBytes(StandardCharsets.US_ASCII))) {
            hello = true;
            prefs.edit().putLong("hello", System.currentTimeMillis()).apply();
            refresh(); status.setText("Received hello"); sendHead();
        } else if (writePending) {
            Outbox before = queue();
            Outbox after = before.acknowledge(data);
            if (after == before) return;
            prefs.edit().putString("queue", after.entries).apply();
            refresh(); finishSession("Delivered");
        }
    }
}
