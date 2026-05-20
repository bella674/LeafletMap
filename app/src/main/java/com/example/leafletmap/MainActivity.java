package com.example.leafletmap; // 請確保這行與你的專案名稱一致

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import org.json.JSONObject;
import java.util.Locale;

public class MainActivity extends AppCompatActivity {
    private final double MOCK_LAT = 22.757849;
    private final double MOCK_LNG = 120.335584;
    private final String MOCK_NAME = "高科大校區";
    private String SERVER_URL = "http://192.168.0.28:8080/location.txt";//換wifi要改這邊
    private android.os.Handler localRendererHandler = new android.os.Handler();

    private WebView webView;
    private TextView tvLocationInfo;
    private LocationManager locationManager;
    private long segmentStartTime;
    private long segmentDurationMillis;
    private double segStartLat, segStartLng, segEndLat, segEndLng;
    private int lastSegmentIndex = -1;
    private boolean isMockInitialized = false;
    private boolean isRendering = false;
    private double currentSegmentBearing = 0.0;
    private boolean isPageLoaded = false;
    private double lastValidBearing = 0.0;
    private double speedMultiplier = 5.0;
    private int uiThrottleCounter = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        try {
            super.onCreate(savedInstanceState);
            setContentView(R.layout.activity_main);

            webView = findViewById(R.id.mapWebView);
            WebSettings webSettings = webView.getSettings();

            webSettings.setJavaScriptEnabled(true);
            webSettings.setDomStorageEnabled(true);
            webSettings.setAllowFileAccess(true);
            webSettings.setAllowContentAccess(true);
            webSettings.setAllowFileAccessFromFileURLs(true);
            webSettings.setAllowUniversalAccessFromFileURLs(true);
            // 刪除原本 new Object() 那一坨，改用這一行
            webView.addJavascriptInterface(new WebAppInterface(this), "Android");
            webView.setWebChromeClient(new android.webkit.WebChromeClient());
            tvLocationInfo = findViewById(R.id.tv_location_info);
            setMockLocation(MOCK_LAT, MOCK_LNG);

            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.LOLLIPOP) {
                webSettings.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
            }
            // 設定 Client 監聽網頁載入狀態
            webView.setWebViewClient(new WebViewClient() {
                @Override
                public void onPageFinished(WebView view, String url) {
                    isPageLoaded = true;
                    // 網頁載入完成後，才命令它去讀取路線檔案
                    webView.evaluateJavascript("loadRoute()", null);
                    // 並且把圖針移到預設的高科大位置
                    webView.evaluateJavascript("updateLocation(" + MOCK_LAT + ", " + MOCK_LNG + ")", null);
                    tvLocationInfo.setText("目前座標：\n緯度: " + MOCK_LAT + "\n經度: " + MOCK_LNG);
                }
            });
            // 載入 Assets 裡的地圖
            webView.loadUrl("file:///android_asset/map.html");

            ImageButton btnBackLocation = findViewById(R.id.btn_back_to_location);
            btnBackLocation.setOnClickListener(v -> {
                // 只要呼叫變數，就不用擔心數字打錯
                webView.evaluateJavascript("updateLocation(" + MOCK_LAT + ", " + MOCK_LNG + ")", null);
                tvLocationInfo.setText("目前座標：\n緯度: " + MOCK_LAT + "\n經度: " + MOCK_LNG);
                Toast.makeText(this, "已回到" + MOCK_NAME, Toast.LENGTH_SHORT).show();
            });
            locationManager = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
            initMockLocation();
        }catch (Exception e) {
            // 如果出錯了，這裡會噴出詳細錯誤
            showErrorToast("GPS 設定失敗: " + e.getMessage());
            android.util.Log.e("MOCK_GPS_ERROR", e.toString());
        }
        // 檢查權限
        //checkPermissionAndStartLocation();
        //moveToLastKnownLocation();
        // 在 onCreate 的最後一行
        startNetworkPolling();
    }

    private void setMockLocation(double lat, double lng) {
        if (!isMockInitialized) return;
        try {
            // 2. 建立假的地理位置物件
            Location mockLocation = new Location(LocationManager.GPS_PROVIDER);
            mockLocation.setLatitude(lat);
            mockLocation.setLongitude(lng);
            mockLocation.setAltitude(0);
            mockLocation.setTime(System.currentTimeMillis());
            mockLocation.setAccuracy(1.0f);
            mockLocation.setElapsedRealtimeNanos(android.os.SystemClock.elapsedRealtimeNanos());

            // 3. 發送假位置給系統
            locationManager.setTestProviderLocation(LocationManager.GPS_PROVIDER, mockLocation);
            runOnUiThread(() -> {
                tvLocationInfo.setText("目前座標：\n緯度: " + lat + "\n經度: " + lng);
            });
        } catch (SecurityException e) {
            // 最常見：沒在開發者選項選取該 App
            showErrorToast("權限不足：請到「開發者選項」將本 App 設為「選取模擬位置應用程式」");
        } catch (IllegalArgumentException e) {
            // 可能是 Provider 已經存在，或者名稱錯誤
            showErrorToast("設定錯誤：GPS 供應者名稱無效或已被佔用");
        } catch (UnsupportedOperationException e) {
            // 該裝置不支援模擬定位
            showErrorToast("硬體錯誤：此裝置不支援模擬位置功能");
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    // 建立一個小工具，確保 Toast 永遠在主執行緒噴出
    private void showErrorToast(String message) {
        runOnUiThread(() ->
                Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show()
        );
    }

    // 當使用者點擊「允許」權限後的執行動作
    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 100 && grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
//            startLocationUpdates();
        }
    }

    private void startNetworkPolling() {
        new Thread(() -> {
            while (true) {
                java.net.HttpURLConnection conn = null;
                try {
                    // 1. 每秒(或依需求)戳一次 Python API 拿到「線段軌跡 JSON」
                    java.net.URL url = new java.net.URL("http://192.168.0.28:8080/api/v1/status");
                    conn = (java.net.HttpURLConnection) url.openConnection();
                    conn.setRequestMethod("GET");
                    conn.setConnectTimeout(2000);
                    conn.setReadTimeout(2000);
                    conn.setUseCaches(false);

                    if (conn.getResponseCode() == 200) {
                        java.io.InputStream is = conn.getInputStream();
                        java.io.BufferedReader reader = new java.io.BufferedReader(new java.io.InputStreamReader(is, "UTF-8"));
                        StringBuilder sb = new StringBuilder();
                        String line;
                        while ((line = reader.readLine()) != null) { sb.append(line); }

                        // 2. 🟢 解析全新的線段 JSON 變數
                        JSONObject json = new JSONObject(sb.toString());
                        int currentIdx = json.getInt("segment_index");

                        android.util.Log.d("NAV_POLL", "收到 API 資料 - 網路 Index: " + currentIdx + ", 本地最後 Index: " + lastSegmentIndex + ", 目前本地是否在渲染: " + isRendering);
                        // (💡 關鍵判斷：如果還是同一個線段，不需要重新設定渲染器)
                        if (currentIdx == lastSegmentIndex) {
                            String name = json.getString("name");
                            String instruction = json.getString("instruction");
                            runOnUiThread(() -> tvLocationInfo.setText("📍 抵達：" + name + "\n💡 指令：" + instruction));

                            if (!isRendering) {
                                // 💡 監聽：如果卡住了，這行 Log 會瘋狂跳出來，告訴我們車子是不是停在終點等 Python
                                android.util.Log.w("NAV_POLL", "【警告】本地動畫已跑完，但 Python 還在同一段！車子原地等待中...");
                                Thread.sleep(30);
                            } else {
                                Thread.sleep(100);
                            }
                            continue;
                        }

                        // 3. 拿到新線段，設定本地渲染器的參數
                        segStartLat = json.getDouble("start_lat");
                        segStartLng = json.getDouble("start_lng");
                        segEndLat = json.getDouble("end_lat");
                        segEndLng = json.getDouble("end_lng");
                        segmentDurationMillis = (long) (json.getDouble("duration_seconds") * 1000);

                        android.util.Log.i("NAV_POLL", "🚀 【切換新線段】Index: " + currentIdx + ", 原始總時間(秒): " + json.getDouble("duration_seconds") + ", 5倍速下預期走(秒): " + (json.getDouble("duration_seconds") / speedMultiplier));

                        double lat1Rad = Math.toRadians(segStartLat);
                        double lat2Rad = Math.toRadians(segEndLat);
                        double deltaLngRad = Math.toRadians(segEndLng - segStartLng);
                        double y = Math.sin(deltaLngRad) * Math.cos(lat2Rad);
                        double x = Math.cos(lat1Rad) * Math.sin(lat2Rad) - Math.sin(lat1Rad) * Math.cos(lat2Rad) * Math.cos(deltaLngRad);
                        double bearing = Math.toDegrees(Math.atan2(y, x));

                        this.currentSegmentBearing = (bearing + 360) % 360;

                        final String name = json.getString("name");
                        final String instruction = json.getString("instruction");

                        // 4. 重設渲染時間與狀態
                        lastSegmentIndex = currentIdx;
                        segmentStartTime = System.currentTimeMillis();
                        isRendering = true;

                        // 5. 啟動高頻率的「本地內插渲染器」
                        startLocalRenderLoop(name, instruction);
                    }
                } catch (Exception e) {
                    android.util.Log.e("API_ERROR", "失敗原因: " + e.toString());
                    isRendering = false; // 網路失敗，停止渲染避免車子瞬移
                }
                try { Thread.sleep(50); } catch (InterruptedException e) { break; } // API 輪詢不需要太頻繁
            }
        }).start();
    }

    // --- 🟢 新增：Android 本地高頻率內插渲染迴圈 (這才是解決流暢度的核心) ---
    private void startLocalRenderLoop(String name, String instruction) {
        // 移除上一次的任務避免疊加
        localRendererHandler.removeCallbacksAndMessages(null);

        localRendererHandler.post(new Runnable() {
            @Override
            public void run() {
                if (!isRendering) return;

                long elapsed = System.currentTimeMillis() - segmentStartTime;
                // 算出當前線段的播放進度 (0 到 1.0)
                double progress = Math.min(1.0, (double) (elapsed * speedMultiplier) / segmentDurationMillis);

                if (uiThrottleCounter % 10 == 0) {
                    android.util.Log.v("NAV_RENDER", "車子前進中 - Progress: " + String.format(Locale.US, "%.2f", progress) + ", 已過去時間(ms): " + elapsed + ", 5倍速總限制時間(ms): " + (segmentDurationMillis / speedMultiplier));
                }

                // 🟢 本地推算：計算這條 LineString 分段上，完美的平滑座標
                double interpolatedLat = interpolate(segStartLat, segEndLat, progress);
                double interpolatedLng = interpolate(segStartLng, segEndLng, progress);

                // 高頻率更新地圖與原生 UI (符合你說的針對路線調速，因為 duration 已經算進去了)
                runOnUiThread(() -> {
                    // 呼叫原本 HTML 的 updateLocation (此時 HTML 收到的是每秒好幾十個微小的點)
                    if (webView != null) {
                        // 🟢 修正：完美填入 4 個參數，將全域角度 currentSegmentBearing 傳遞給網頁
                        String jsCommand = String.format(Locale.US,
                                "updateLocation(%f, %f, '%s', %f)",
                                interpolatedLat, interpolatedLng, name, currentSegmentBearing
                        );
                        webView.evaluateJavascript(jsCommand, null);
                    }
                    uiThrottleCounter++;
                    if (uiThrottleCounter % 10 == 0) { // 每 10 幀（約 0.3 秒）才真正重繪文字，完美解決閃爍
                        tvLocationInfo.setText(String.format(Locale.US,
                                "📍 抵達：%s\n💡 指令：%s\n座標: %.6f, %.6f",
                                name, instruction, interpolatedLat, interpolatedLng));
                        uiThrottleCounter = 0; // 歸零
                    }
                });

                // 如果這段路還沒走完，繼續發送下一幀本地渲染
                if (progress < 1.0) {
                    // 💡 關鍵：這裡的頻率是「每 30 毫秒」更新一次畫面！這就是車子絲滑行駛的秘密。
                    localRendererHandler.postDelayed(this, 30);
                } else {
                    android.util.Log.w("NAV_RENDER", "🏁 目的地抵達！進度已滿 1.0。車子即將停下，等待下一段線段...");
                    // 走完這段了，等待網路輪詢拿到下一個 segment
                    isRendering = false;
                }
            }
        });
    }

    // --- 工具函式：計算兩點之間的線性內插 (Interpolation) ---
    private double interpolate(double start, double end, double progress) {
        return start + (end - start) * progress;
    }

    public class WebAppInterface {
        Context mContext;

        WebAppInterface(Context c) {
            mContext = c;
        }

        @android.webkit.JavascriptInterface  // 👈 這個 Annotation 絕對不能漏！
        public String getGeoJsonRoute() {
            // 直接讀取 assets 裡面的原裝 geojson 檔案
            return loadJSONFromAsset(mContext, "nkust_full_route.geojson");
        }
    }

    private void initMockLocation() {
        try {
            // 如果原本就有，先清掉一次
            if (locationManager.getProvider(LocationManager.GPS_PROVIDER) != null) {
                locationManager.removeTestProvider(LocationManager.GPS_PROVIDER);
            }
            // 🟢 這裡只執行「這輩子唯一一次」的開啟動作
            locationManager.addTestProvider(
                    LocationManager.GPS_PROVIDER,
                    false, false, false, false, true, true, true,
                    android.location.provider.ProviderProperties.POWER_USAGE_LOW,
                    android.location.provider.ProviderProperties.ACCURACY_FINE
            );
            locationManager.setTestProviderEnabled(LocationManager.GPS_PROVIDER, true);
            isMockInitialized = true;
        } catch (Exception e) {
            android.util.Log.e("MOCK_INIT", "初始化失敗: " + e.getMessage());
        }
    }

    private String loadJSONFromAsset(Context context, String fileName) {
        String json = null;
        try {
            java.io.InputStream is = context.getAssets().open(fileName);
            int size = is.available();
            byte[] buffer = new byte[size];
            is.read(buffer);
            is.close();
            json = new String(buffer, "UTF-8");
        } catch (java.io.IOException ex) {
            ex.printStackTrace();
            return null;
        }
        return json;
    }

}