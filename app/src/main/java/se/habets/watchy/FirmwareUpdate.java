package se.habets.watchy;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.os.*;
import android.view.WindowManager;
import android.widget.*;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.Collections;
import java.util.Locale;
import java.util.UUID;

@SuppressLint("MissingPermission") // The companion checks runtime permissions before opening this screen.
public final class FirmwareUpdate extends Activity {
    private static final UUID ADVERTISEMENT = UUID.fromString("cd77498e-1ac8-48b6-aba8-4161c7342fce");
    private static final UUID SERVICE = UUID.fromString("86b12865-4b70-4893-8ce6-9864fc00374d");
    private static final UUID WRITE = UUID.fromString("86b12866-4b70-4893-8ce6-9864fc00374d");
    private static final UUID CCC = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    private static final byte[] ACK = {1, 2, 3, 4, 5};
    private static final int PACKET_SIZE = 512;
    private static final int SLOT_SIZE = 0x1e0000;
    private static final int MIN_MTU = PACKET_SIZE + 3;
    private static final long TIMEOUT = 12000;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private BluetoothLeScanner scanner;
    private ScanCallback scan;
    private BluetoothGatt link;
    private BluetoothGattCharacteristic writer;
    private Runnable deadline;
    private AlertDialog confirmation;
    private Button start, cancel;
    private TextView status, speed;
    private ProgressBar progress;
    private byte[] image;
    private int sent, packetSize;
    private long transferStarted;
    private boolean acknowledged, writeComplete;
    private boolean active;
    private boolean waitingForRestart;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(16 * getResources().getDisplayMetrics().density);
        layout.setOnApplyWindowInsetsListener((view, insets) -> {
            view.setPadding(pad, pad + insets.getSystemWindowInsetTop(), pad,
                            pad + insets.getSystemWindowInsetBottom());
            return insets;
        });
        setContentView(layout);
        TextView instructions = new TextView(this);
        instructions.setText("Requires Watchy v2.0 with Minimal SPIFFS. On the watch, select Update Firmware and press Menu again.");
        layout.addView(instructions);
        status = new TextView(this);
        layout.addView(status);
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        layout.addView(progress);
        speed = new TextView(this);
        layout.addView(speed);
        start = new Button(this);
        start.setText("Find Watchy");
        start.setOnClickListener(view -> discover());
        layout.addView(start);
        cancel = new Button(this);
        cancel.setText("Cancel update");
        cancel.setEnabled(false);
        cancel.setOnClickListener(view -> finishAttempt("Update cancelled"));
        layout.addView(cancel);
        try (InputStream input = getAssets().open("firmware.ino.bin");
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
            byte[] bundled = output.toByteArray();
            if (bundled.length < 36 || bundled.length > SLOT_SIZE ||
                (bundled[0] & 0xff) != 0xe9 || bundled[12] != 0 || bundled[13] != 0)
                throw new IOException("Invalid bundled firmware image");
            // The legacy receiver treats a nonempty short packet as the end marker.
            // A padding byte after the ESP32 image does not change its checksum.
            if (bundled.length % PACKET_SIZE == 0) {
                if (bundled.length == SLOT_SIZE) throw new IOException("Bundled image leaves no room for the OTA end marker");
                bundled = Arrays.copyOf(bundled, bundled.length + 1);
                bundled[bundled.length - 1] = (byte) 0xff;
            }
            image = bundled;
            progress.setMax(image.length);
            status.setText("Bundled firmware ready");
        } catch (IOException error) {
            status.setText(error.getMessage());
            start.setEnabled(false);
        }
    }

    private void deadline(String failure, long wait) {
        clearDeadline();
        deadline = () -> finishAttempt(failure);
        handler.postDelayed(deadline, wait);
    }

    private void clearDeadline() {
        if (deadline != null) handler.removeCallbacks(deadline);
        deadline = null;
    }

    private void discover() {
        BluetoothAdapter adapter = getSystemService(BluetoothManager.class).getAdapter();
        scanner = adapter == null ? null : adapter.getBluetoothLeScanner();
        if (scanner == null) {
            status.setText("Enable Bluetooth to update");
            return;
        }
        active = true;
        sent = 0;
        progress.setProgress(0);
        speed.setText("");
        start.setEnabled(false);
        cancel.setEnabled(true);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        status.setText("Looking for Watchy BLE OTA");
        String selected = getSharedPreferences("messages", MODE_PRIVATE).getString("watch", "");
        ScanFilter.Builder filter = new ScanFilter.Builder().setServiceUuid(new ParcelUuid(ADVERTISEMENT));
        if (!selected.isEmpty()) filter.setDeviceAddress(selected);
        scan = new ScanCallback() {
            @Override public void onScanFailed(int error) {
                if (scan == this) finishAttempt("Bluetooth scan failed (" + error + ")");
            }
            @Override public void onScanResult(int type, ScanResult result) {
                if (scan != this) return;
                stopScan();
                clearDeadline();
                BluetoothDevice target = result.getDevice();
                confirmation = new AlertDialog.Builder(FirmwareUpdate.this)
                    .setTitle("Update Watchy firmware?")
                    .setMessage("Install the bundled firmware on " + target.getAddress() + "?")
                    .setPositiveButton("Install", (dialog, which) -> connect(target))
                    .setNegativeButton("Cancel", (dialog, which) -> finishAttempt("Update cancelled"))
                    .setOnCancelListener(dialog -> finishAttempt("Update cancelled"))
                    .show();
            }
        };
        scanner.startScan(Collections.singletonList(filter.build()),
            new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), scan);
        deadline("Watchy BLE OTA was not found", 20000);
    }

    private void stopScan() {
        if (scan != null) scanner.stopScan(scan);
        scan = null;
    }

    private void connect(BluetoothDevice target) {
        if (!active) return;
        status.setText("Connecting to Watchy");
        link = target.connectGatt(this, false, callbacks, BluetoothDevice.TRANSPORT_LE);
        if (link == null) finishAttempt("Could not open a Bluetooth connection");
        else deadline("Bluetooth connection timed out", TIMEOUT);
    }

    private void finishAttempt(String result) {
        active = false;
        waitingForRestart = false;
        clearDeadline();
        stopScan();
        if (confirmation != null) confirmation.dismiss();
        confirmation = null;
        BluetoothGatt old = link;
        link = null;
        writer = null;
        if (old != null) {
            old.disconnect();
            old.close();
        }
        start.setEnabled(image != null);
        cancel.setEnabled(false);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        status.setText(result);
    }

    @Override protected void onStop() {
        if (active) finishAttempt("Update stopped when the screen closed");
        super.onStop();
    }

    private void writePacket() {
        if (sent == image.length) {
            waitingForRestart = true;
            status.setText("All packets acknowledged. Check the watch for completion and reboot.");
            deadline("Transfer acknowledged. Check the watch to confirm the update.", TIMEOUT);
            return;
        }
        clearDeadline();
        packetSize = Math.min(PACKET_SIZE, image.length - sent);
        byte[] packet = Arrays.copyOfRange(image, sent, sent + packetSize);
        acknowledged = false;
        writeComplete = false;
        status.setText("Updating " + sent + " / " + image.length + " bytes");
        boolean started;
        if (Build.VERSION.SDK_INT >= 33) {
            started = link.writeCharacteristic(writer, packet, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)
                == BluetoothStatusCodes.SUCCESS;
        } else {
            writer.setValue(packet);
            writer.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
            started = link.writeCharacteristic(writer);
        }
        if (started) deadline("No acknowledgment at byte " + sent, TIMEOUT);
        else finishAttempt("Could not start write at byte " + sent);
    }

    private void advance() {
        if (!writeComplete || !acknowledged || waitingForRestart) return;
        sent += packetSize;
        progress.setProgress(sent);
        long elapsed = Math.max(1, SystemClock.elapsedRealtime() - transferStarted);
        double kibPerSecond = sent * 1000.0 / elapsed / 1024;
        speed.setText(String.format(Locale.getDefault(), "%.1f KiB/s average", kibPerSecond));
        writePacket();
    }

    private final BluetoothGattCallback callbacks = new BluetoothGattCallback() {
        @Override public void onConnectionStateChange(BluetoothGatt gatt, int code, int state) {
            handler.post(() -> {
                if (gatt != link) return;
                if (state == BluetoothProfile.STATE_DISCONNECTED || code != BluetoothGatt.GATT_SUCCESS) {
                    finishAttempt(waitingForRestart ? "Transfer acknowledged. Check the watch for its reboot." :
                        "Bluetooth disconnected at byte " + sent + " (" + code + ")");
                } else if (state == BluetoothProfile.STATE_CONNECTED && !gatt.requestMtu(517)) {
                    finishAttempt("Could not request the OTA packet size");
                }
            });
        }

        @Override public void onMtuChanged(BluetoothGatt gatt, int mtu, int code) {
            handler.post(() -> {
                if (gatt != link) return;
                if (code != BluetoothGatt.GATT_SUCCESS || mtu < MIN_MTU) {
                    finishAttempt("Watchy OTA needs a Bluetooth MTU of at least " + MIN_MTU + " (got " + mtu + ")");
                } else if (!gatt.discoverServices()) {
                    finishAttempt("Could not start OTA service discovery");
                } else {
                    deadline("OTA service discovery timed out", TIMEOUT);
                }
            });
        }

        @Override public void onServicesDiscovered(BluetoothGatt gatt, int code) {
            handler.post(() -> {
                if (gatt != link) return;
                BluetoothGattService service = gatt.getService(SERVICE);
                writer = service == null ? null : service.getCharacteristic(WRITE);
                BluetoothGattDescriptor descriptor = writer == null ? null : writer.getDescriptor(CCC);
                if (code != BluetoothGatt.GATT_SUCCESS || descriptor == null ||
                    !gatt.setCharacteristicNotification(writer, true)) {
                    finishAttempt("OTA service or acknowledgment notifications unavailable");
                    return;
                }
                byte[] enable = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE;
                boolean started;
                if (Build.VERSION.SDK_INT >= 33) {
                    started = gatt.writeDescriptor(descriptor, enable) == BluetoothStatusCodes.SUCCESS;
                } else {
                    descriptor.setValue(enable);
                    started = gatt.writeDescriptor(descriptor);
                }
                if (started) deadline("OTA notification subscription timed out", TIMEOUT);
                else finishAttempt("Could not subscribe to OTA acknowledgments");
            });
        }

        @Override public void onDescriptorWrite(BluetoothGatt gatt, BluetoothGattDescriptor descriptor, int code) {
            handler.post(() -> {
                if (gatt != link || !CCC.equals(descriptor.getUuid())) return;
                if (code == BluetoothGatt.GATT_SUCCESS) {
                    transferStarted = SystemClock.elapsedRealtime();
                    writePacket();
                } else {
                    finishAttempt("OTA notification subscription failed (" + code + ")");
                }
            });
        }

        @Override public void onCharacteristicWrite(BluetoothGatt gatt, BluetoothGattCharacteristic characteristic, int code) {
            handler.post(() -> {
                if (gatt != link || !WRITE.equals(characteristic.getUuid())) return;
                if (code != BluetoothGatt.GATT_SUCCESS) {
                    finishAttempt("Firmware write failed at byte " + sent + " (" + code + ")");
                    return;
                }
                writeComplete = true;
                advance();
            });
        }

        @Override public void onCharacteristicChanged(BluetoothGatt gatt, BluetoothGattCharacteristic characteristic) {
            if (Build.VERSION.SDK_INT < 33 && characteristic.getValue() != null) {
                onCharacteristicChanged(gatt, characteristic, characteristic.getValue().clone());
            }
        }

        @Override public void onCharacteristicChanged(BluetoothGatt gatt, BluetoothGattCharacteristic characteristic, byte[] value) {
            if (!WRITE.equals(characteristic.getUuid()) || !Arrays.equals(value, ACK)) return;
            handler.post(() -> {
                if (gatt != link) return;
                acknowledged = true;
                advance();
            });
        }
    };
}
