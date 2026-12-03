package se.habets.watchy;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.PendingIntent;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.ParcelUuid;
import java.util.ArrayList;
import java.util.Collections;

@SuppressLint("MissingPermission")
public class WatchDiscovery extends BroadcastReceiver {
    private static final String SCAN = "se.habets.watchy.SCAN_RESULT";
    private static final String REPLACED = "android.intent.action.MY_PACKAGE_REPLACED";

    private static boolean granted(Context context, String permission) {
        return context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    static boolean backgroundPermitted(Context context) {
        if (Build.VERSION.SDK_INT >= 31)
            return granted(context, Manifest.permission.BLUETOOTH_SCAN) &&
                   granted(context, Manifest.permission.BLUETOOTH_CONNECT);
        return granted(context, Manifest.permission.ACCESS_FINE_LOCATION) &&
            (Build.VERSION.SDK_INT < 29 || granted(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION));
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("messages", Context.MODE_PRIVATE);
    }

    static int register(Context context) {
        String address = prefs(context).getString("watch", "");
        if (address.isEmpty() || !backgroundPermitted(context)) return -1;
        BluetoothAdapter adapter = context.getSystemService(BluetoothManager.class).getAdapter();
        if (adapter == null || !adapter.isEnabled()) return -1;
        BluetoothLeScanner scanner = adapter.getBluetoothLeScanner();
        if (scanner == null) return -1;
        Intent intent = new Intent(context, WatchDiscovery.class).setAction(SCAN);
        int flags = Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0;
        PendingIntent result = PendingIntent.getBroadcast(context, 0, intent, flags);
        ScanFilter filter = new ScanFilter.Builder().setDeviceAddress(address)
            .setServiceUuid(new ParcelUuid(WatchSession.SERVICE)).build();
        return scanner.startScan(Collections.singletonList(filter), new ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), result);
    }

    @Override public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(action) || REPLACED.equals(action) ||
            (BluetoothAdapter.ACTION_STATE_CHANGED.equals(action) &&
             intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, 0) == BluetoothAdapter.STATE_ON)) {
            register(context);
            return;
        }
        if (!SCAN.equals(action) || !backgroundPermitted(context)) return;
        int error = intent.getIntExtra(BluetoothLeScanner.EXTRA_ERROR_CODE, 0);
        if (error != 0) {
            prefs(context).edit().putString("status",
                "Background scan failed (" + error + "). Tap Connect to retry.").apply();
            return;
        }
        ArrayList<ScanResult> results = intent.getParcelableArrayListExtra(BluetoothLeScanner.EXTRA_LIST_SCAN_RESULT);
        if (results == null) return;
        String address = prefs(context).getString("watch", "");
        for (ScanResult result : results) {
            if (address.equals(result.getDevice().getAddress())) {
                PendingResult pending = goAsync();
                WatchSession.get(context).open(result.getDevice(), pending::finish);
                return;
            }
        }
    }
}
