package app.geardisplay;

import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.os.Handler;

import java.util.UUID;

/**
 * Link to the trainer's gear channel. It retries until closed.
 * It writes only two things: the gear query, and the step size when the rider asks for it.
 */
final class TrainerLink extends BluetoothGattCallback {
    interface Listener {
        void onConnected();
        void onLost();
        void onNoGearService();
        void onFrame(byte[] frame);
    }

    static UUID uuid(int id) {
        return UUID.fromString(String.format("%08x-0000-1000-8000-00805f9b34fb", id));
    }

    static final UUID SERVICE = uuid(0xFD00);
    private static final UUID NOTIFY = uuid(0xFD09);
    private static final UUID WRITE = uuid(0xFD0A);
    private static final UUID CLIENT_CONFIG = uuid(0x2902);
    private static final byte[] GEAR_QUERY = {(byte) 0xA5, 0x04, 0x17, (byte) 0xC0};
    private static final long SETUP_TIMEOUT_MS = 15_000;

    private final Context context;
    private final BluetoothDevice device;
    private final Handler main;
    private final Listener listener;
    private final Runnable retry = this::open;
    private final Runnable timeout = this::lost;
    private final Runnable query = () -> write(GEAR_QUERY);

    private BluetoothGatt gatt;
    private long delay = 1000;
    private boolean closed;
    private boolean ready;
    private boolean stepSent;

    TrainerLink(Context context, BluetoothDevice device, Handler main, Listener listener) {
        this.context = context.getApplicationContext();
        this.device = device;
        this.main = main;
        this.listener = listener;
    }

    void open() {
        if (closed) return;
        main.postDelayed(timeout, SETUP_TIMEOUT_MS);
        gatt = device.connectGatt(context, false, this, BluetoothDevice.TRANSPORT_LE);
    }

    void close() {
        closed = true;
        release();
    }

    private void release() {
        main.removeCallbacks(retry);
        main.removeCallbacks(timeout);
        main.removeCallbacks(query);
        ready = false;
        stepSent = false;
        if (gatt == null) return;
        gatt.disconnect();
        gatt.close();
        gatt = null;
    }

    private void lost() {
        if (closed) return;
        release();
        listener.onLost();
        main.postDelayed(retry, delay);
        delay = Math.min(delay * 2, 10_000);
    }

    /** Runs on the main thread, and only if the event belongs to the live connection. */
    private void handle(BluetoothGatt source, Runnable action) {
        main.post(() -> { if (!closed && source == gatt) action.run(); });
    }

    @Override
    public void onConnectionStateChange(BluetoothGatt g, int status, int state) {
        handle(g, () -> {
            if (status != BluetoothGatt.GATT_SUCCESS || state == BluetoothProfile.STATE_DISCONNECTED) lost();
            else if (state == BluetoothProfile.STATE_CONNECTED && !g.discoverServices()) lost();
        });
    }

    @Override
    public void onServicesDiscovered(BluetoothGatt g, int status) {
        handle(g, () -> {
            if (status != BluetoothGatt.GATT_SUCCESS) { lost(); return; }
            BluetoothGattService service = g.getService(SERVICE);
            BluetoothGattCharacteristic notify = service == null ? null : service.getCharacteristic(NOTIFY);
            BluetoothGattDescriptor config = notify == null ? null : notify.getDescriptor(CLIENT_CONFIG);
            if (config == null || service.getCharacteristic(WRITE) == null) { listener.onNoGearService(); return; }
            g.setCharacteristicNotification(notify, true);
            config.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
            if (!g.writeDescriptor(config)) lost();
        });
    }

    /** Notifications are on. The trainer only pushes changes, so ask once for the starting gear. */
    @Override
    public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor d, int status) {
        handle(g, () -> {
            if (status != BluetoothGatt.GATT_SUCCESS) { lost(); return; }
            main.removeCallbacks(timeout);
            delay = 1000;
            ready = true;
            listener.onConnected();
            if (!write(GEAR_QUERY)) lost();
        });
    }

    private boolean write(byte[] command) {
        if (closed || !ready || gatt == null) return false;
        BluetoothGattCharacteristic c = gatt.getService(SERVICE).getCharacteristic(WRITE);
        boolean acknowledged = (c.getProperties() & BluetoothGattCharacteristic.PROPERTY_WRITE) != 0;
        c.setWriteType(acknowledged ? BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                : BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);
        c.setValue(command);
        return gatt.writeCharacteristic(c);
    }

    /** Asks the trainer to change its step size. The gear report that follows shows whether it did. */
    boolean setStep(int step) {
        stepSent = write(Gear.setStepCommand(step));
        return stepSent;
    }

    @Override
    public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic c, int status) {
        handle(g, () -> {
            if (!stepSent) return;
            stepSent = false;
            main.postDelayed(query, 400);   // give the trainer a moment, then read the mode back
        });
    }

    // The older callback is used on purpose: every Android version still calls it.
    @Override
    public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c) {
        byte[] value = c.getValue();
        if (value == null || !NOTIFY.equals(c.getUuid())) return;
        byte[] frame = value.clone();
        handle(g, () -> listener.onFrame(frame));
    }
}
