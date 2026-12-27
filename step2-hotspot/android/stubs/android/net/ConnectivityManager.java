package android.net;

import android.os.Handler;

// 仅用于编译：暴露 Android 8.1 隐藏的 tethering API，不打进 APK
public class ConnectivityManager {
    public static final int TYPE_MOBILE = 0;
    public static final int TETHERING_WIFI = 0;

    public static abstract class OnStartTetheringCallback {
        public OnStartTetheringCallback() {}
        public void onTetheringStarted() {}
        public void onTetheringFailed() {}
    }

    public void startTethering(int type, boolean showProvisioningUi, OnStartTetheringCallback callback, Handler handler) {}
    public void stopTethering(int type) {}
    public String[] getTetheredIfaces() { return null; }
    public Network[] getAllNetworks() { return null; }
    public NetworkCapabilities getNetworkCapabilities(Network network) { return null; }
    public LinkProperties getLinkProperties(Network network) { return null; }
    public NetworkInfo getNetworkInfo(Network network) { return null; }
}
