package com.example.apptest;

import android.app.AlertDialog;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.ProgressDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.PopupMenu;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;
import androidx.constraintlayout.widget.ConstraintLayout;

import com.google.android.material.floatingactionbutton.FloatingActionButton;

import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken;
import org.eclipse.paho.client.mqttv3.MqttCallback;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import org.json.JSONObject;
import org.json.JSONArray;

import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import java.security.cert.X509Certificate;

public class MainActivity extends AppCompatActivity implements DeviceAdapter.OnDeviceActionListener {
    private static final String BROKER = "ssl://e40504b21fae4aac951e4629983f2823.s1.eu.hivemq.cloud:8883";
    private static final String USERNAME = "rainychameleon5";
    private static final String PASSWORD = "Khongnho5@";
    private static final int MAX_RECONNECT_ATTEMPTS = 5;
    private static final int RECONNECT_DELAY_MS = 5000;
    private static final int MQTT_KEEP_ALIVE_INTERVAL = 30;
    private static final int MQTT_CONNECTION_TIMEOUT = 30;
    private static final int MAX_MESSAGE_QUEUE_SIZE = 100;
    private static final String CHANNEL_ID = "alert_channel";
    private static final int NOTIFICATION_ID = 1;

    public interface ThresholdSettingsListener {
        void onShowThresholdSettings(String deviceName, String topic);
    }

    private ThresholdSettingsListener thresholdSettingsListener;

    public void setThresholdSettingsListener(ThresholdSettingsListener listener) {
        this.thresholdSettingsListener = listener;
    }

    public void showThresholdSettings(String deviceName, String topic) {
        if (thresholdSettingsListener != null) {
            thresholdSettingsListener.onShowThresholdSettings(deviceName, topic);
        }
    }

    public void showThresholdSettingsFromAdapter(String deviceName, String topic) {
        showThresholdSettingsDialog(deviceName, topic);
    }

    private RecyclerView recyclerView;
    private TextView tvEmpty;
    private FloatingActionButton fabAdd;
    private DeviceAdapter adapter;
    private List<String> deviceNames;
    private List<String> topics;
    private MqttClient mqttClient;
    private ViewPager2 viewPager;
    private ConstraintLayout layoutDeviceList;
    private ProgressDialog progressDialog;
    private final AtomicBoolean isActivityActive = new AtomicBoolean(true);
    private int reconnectAttempts = 0;
    private Thread backgroundThread;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Map<String, List<MqttMessage>> messageQueue = new HashMap<>();
    private final AtomicBoolean isProcessingMessages = new AtomicBoolean(false);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            setContentView(R.layout.activity_main);
            
            // Tạo notification channel
            createNotificationChannel();
            
            // Khởi tạo các thành phần cơ bản
            initializeComponents();
            
            // Thiết lập giao diện người dùng
            setupUI();
            
            // Bắt đầu tải dữ liệu trong background
            startBackgroundLoading();
        } catch (Exception e) {
            e.printStackTrace();
            showError("Lỗi khởi tạo ứng dụng: " + e.getMessage());
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                "Cảnh báo",
                NotificationManager.IMPORTANCE_HIGH
            );
            channel.setDescription("Kênh thông báo cảnh báo");
            channel.enableLights(true);
            channel.enableVibration(true);
            channel.setVibrationPattern(new long[]{0, 500, 200, 500});
            
            NotificationManager notificationManager = getSystemService(NotificationManager.class);
            notificationManager.createNotificationChannel(channel);
        }
    }

    private void initializeComponents() {
        // Khởi tạo danh sách thiết bị và topics
        deviceNames = new ArrayList<>();
        topics = new ArrayList<>();
        
        // Khởi tạo ProgressDialog để hiển thị trạng thái loading
        progressDialog = new ProgressDialog(this);
        progressDialog.setMessage("Đang tải dữ liệu...");
        progressDialog.setCancelable(false);
    }

    private void setupUI() {
        try {
            // Tìm và khởi tạo các view
            recyclerView = findViewById(R.id.recyclerView);
            tvEmpty = findViewById(R.id.tvEmpty);
            fabAdd = findViewById(R.id.fabAdd);
            viewPager = findViewById(R.id.viewPager);
            layoutDeviceList = findViewById(R.id.layoutDeviceList);

            // Thiết lập RecyclerView
            if (recyclerView != null) {
                recyclerView.setLayoutManager(new LinearLayoutManager(this));
                adapter = new DeviceAdapter(deviceNames, topics, this);
                recyclerView.setAdapter(adapter);
            }

            // Thiết lập nút thêm thiết bị
            if (fabAdd != null) {
                fabAdd.setOnClickListener(v -> showAddDeviceDialog());
            }

            // Vô hiệu hóa tính năng vuốt của ViewPager
            if (viewPager != null) {
                viewPager.setUserInputEnabled(false);
            }

            showLoading();
        } catch (Exception e) {
            e.printStackTrace();
            showError("Lỗi thiết lập giao diện: " + e.getMessage());
        }
    }

    private void startBackgroundLoading() {
        if (backgroundThread != null && backgroundThread.isAlive()) {
            backgroundThread.interrupt();
        }

        backgroundThread = new Thread(() -> {
            try {
                if (!isActivityActive.get()) return;

                loadSavedDevices();

                connectMqtt();

                if (!isActivityActive.get()) return;

                mainHandler.post(() -> {
                    try {
                        if (!isActivityActive.get()) return;
                        setupViewPager();
                        hideLoading();
                    } catch (Exception e) {
                        e.printStackTrace();
                        showError("Lỗi khi thiết lập giao diện: " + e.getMessage());
                    }
                });
            } catch (Exception e) {
                e.printStackTrace();
                if (isActivityActive.get()) {
                    mainHandler.post(() -> {
                        hideLoading();
                        showError("Lỗi khi tải dữ liệu: " + e.getMessage());
                    });
                }
            }
        });
        backgroundThread.start();
    }

    private void connectMqtt() {
        try {
            // Đóng kết nối MQTT cũ nếu có
            if (mqttClient != null) {
                try {
                    if (mqttClient.isConnected()) {
                        mqttClient.disconnect();
                    }
                    mqttClient.close();
                } catch (MqttException e) {
                    e.printStackTrace();
                }
            }

            // Khởi tạo MQTT client mới
            mqttClient = new MqttClient(BROKER, MqttClient.generateClientId(), new MemoryPersistence());
            MqttConnectOptions options = new MqttConnectOptions();
            options.setUserName(USERNAME);
            options.setPassword(PASSWORD.toCharArray());
            options.setCleanSession(true);
            options.setAutomaticReconnect(true);
            options.setConnectionTimeout(MQTT_CONNECTION_TIMEOUT);
            options.setKeepAliveInterval(MQTT_KEEP_ALIVE_INTERVAL);
            options.setSocketFactory(getSSLSocketFactory());

            // Thiết lập callback cho MQTT
            mqttClient.setCallback(new MqttCallback() {
                @Override
                public void connectionLost(Throwable cause) {
                    if (!isActivityActive.get()) return;
                    handleConnectionLost();
                }

                @Override
                public void messageArrived(String topic, MqttMessage message) {
                    if (!isActivityActive.get() || message == null) return;
                    handleMessageArrived(topic, message);
                }

                @Override
                public void deliveryComplete(IMqttDeliveryToken token) {
                    reconnectAttempts = 0;
                }
            });

            // Kết nối MQTT
            mqttClient.connect(options);
            reconnectAttempts = 0;
            subscribeToTopics();
        } catch (Exception e) {
            e.printStackTrace();
            mainHandler.post(() -> showError("Lỗi kết nối MQTT: " + e.getMessage()));
        }
    }

    private void handleConnectionLost() {
        mainHandler.post(() -> {
            try {
                // Thử kết nối lại nếu chưa vượt quá số lần cho phép
                if (reconnectAttempts < MAX_RECONNECT_ATTEMPTS) {
                    reconnectAttempts++;
                    showError("Mất kết nối. Đang thử kết nối lại lần " + reconnectAttempts);
                    mainHandler.postDelayed(() -> {
                        if (isActivityActive.get() && mqttClient != null) {
                            try {
                                mqttClient.reconnect();
                            } catch (MqttException e) {
                                e.printStackTrace();
                                connectMqtt();
                            }
                        }
                    }, RECONNECT_DELAY_MS);
                } else {
                    // Thông báo lỗi và thử kết nối lại từ đầu
                    showError("Không thể kết nối lại. Vui lòng kiểm tra kết nối mạng.");
                    mainHandler.postDelayed(() -> {
                        reconnectAttempts = 0;
                        if (isActivityActive.get()) {
                            connectMqtt();
                        }
                    }, RECONNECT_DELAY_MS * 2);
                }
            } catch (Exception e) {
                e.printStackTrace();
            }
        });
    }

    private void handleMessageArrived(String topic, MqttMessage message) {
        // Thêm message vào queue
        synchronized (messageQueue) {
            if (!messageQueue.containsKey(topic)) {
                messageQueue.put(topic, new ArrayList<>());
            }
            List<MqttMessage> queue = messageQueue.get(topic);
            if (queue.size() >= MAX_MESSAGE_QUEUE_SIZE) {
                queue.remove(0);
            }
            queue.add(message);
        }

        // Xử lý message nếu chưa đang xử lý
        if (!isProcessingMessages.get()) {
            processMessageQueue();
        }
    }

    private void processMessageQueue() {
        if (isProcessingMessages.get() || !isActivityActive.get()) return;
        isProcessingMessages.set(true);

        mainHandler.post(() -> {
            try {
                if (!isActivityActive.get() || isFinishing()) {
                    isProcessingMessages.set(false);
                    return;
                }

                synchronized (messageQueue) {
                    for (Map.Entry<String, List<MqttMessage>> entry : messageQueue.entrySet()) {
                        if (!isActivityActive.get() || isFinishing()) break;
                        
                        String topic = entry.getKey();
                        if (topic == null) continue;
                        
                        List<MqttMessage> messages = entry.getValue();
                        if (messages == null) continue;
                        
                        for (MqttMessage message : messages) {
                            if (!isActivityActive.get() || isFinishing()) break;
                            
                            try {
                                // Xử lý dữ liệu từ message
                                String payload = new String(message.getPayload());
                                if (payload == null || payload.isEmpty()) continue;

                                JSONObject jsonObject = new JSONObject(payload);
                                Map<String, String> data = new HashMap<>();
                                
                                // Đọc ngưỡng cảnh báo từ SharedPreferences
                                SharedPreferences prefs = getSharedPreferences("DevicePrefs", MODE_PRIVATE);
                                String savedThresholds = prefs.getString("saved_thresholds", "{}");
                                JSONObject thresholdsJson = new JSONObject(savedThresholds);
                                
                                // Trích xuất dữ liệu từ JSON với kiểm tra null và cảnh báo
                                try {
                                    if (jsonObject.has("ambient_temp")) {
                                        String temp = jsonObject.getString("ambient_temp");
                                        if (temp != null) {
                                            data.put("temp1", temp);
                                            // Kiểm tra ngưỡng nhiệt độ môi trường
                                            if (thresholdsJson.has(topic)) {
                                                JSONObject topicThresholds = thresholdsJson.getJSONObject(topic);
                                                double threshold = topicThresholds.getDouble("ambient_temp");
                                                double currentTemp = Double.parseDouble(temp);
                                                if (currentTemp > threshold) {
                                                    showAlert("Cảnh báo nhiệt độ môi trường", 
                                                        String.format("Nhiệt độ môi trường (%.1f°C) vượt ngưỡng (%.1f°C)", 
                                                        currentTemp, threshold));
                                                }
                                            }
                                        }
                                    }
                                    
                                    if (jsonObject.has("object_temp")) {
                                        String temp = jsonObject.getString("object_temp");
                                        if (temp != null) {
                                            data.put("temp2", temp);
                                            // Kiểm tra ngưỡng nhiệt độ đối tượng
                                            if (thresholdsJson.has(topic)) {
                                                JSONObject topicThresholds = thresholdsJson.getJSONObject(topic);
                                                double threshold = topicThresholds.getDouble("object_temp");
                                                double currentTemp = Double.parseDouble(temp);
                                                if (currentTemp > threshold) {
                                                    showAlert("Cảnh báo nhiệt độ đối tượng", 
                                                        String.format("Nhiệt độ đối tượng (%.1f°C) vượt ngưỡng (%.1f°C)", 
                                                        currentTemp, threshold));
                                                }
                                            }
                                        }
                                    }
                                    
                                    if (jsonObject.has("co_level")) {
                                        String co = jsonObject.getString("co_level");
                                        if (co != null) {
                                            data.put("co_level", co);
                                            // Kiểm tra ngưỡng nồng độ CO
                                            if (thresholdsJson.has(topic)) {
                                                JSONObject topicThresholds = thresholdsJson.getJSONObject(topic);
                                                double threshold = topicThresholds.getDouble("co_level");
                                                double currentCO = Double.parseDouble(co);
                                                if (currentCO > threshold) {
                                                    showAlert("Cảnh báo nồng độ CO", 
                                                        String.format("Nồng độ CO (%.1f ppm) vượt ngưỡng (%.1f ppm)", 
                                                        currentCO, threshold));
                                                }
                                            }
                                        }
                                    }

                                    // Các xử lý khác giữ nguyên
                                    if (jsonObject.has("analog")) {
                                        String analog = jsonObject.getString("analog");
                                        if (analog != null) data.put("analog", analog);
                                    }
                                    if (jsonObject.has("latitude") && jsonObject.has("longitude")) {
                                        String lat = jsonObject.getString("latitude");
                                        String lng = jsonObject.getString("longitude");
                                        if (lat != null && lng != null) {
                                            data.put("latitude", lat);
                                            data.put("longitude", lng);
                                        }
                                    }
                                    if (jsonObject.has("google_maps_link")) {
                                        String link = jsonObject.getString("google_maps_link");
                                        if (link != null) data.put("google_maps_link", link);
                                    }
                                } catch (Exception e) {
                                    e.printStackTrace();
                                    continue;
                                }

                                // Cập nhật UI với dữ liệu mới
                                if (isActivityActive.get() && !isFinishing() && 
                                    topics != null && topics.contains(topic) && 
                                    viewPager != null && viewPager.getAdapter() instanceof TopicPagerAdapter) {
                                    try {
                                        ((TopicPagerAdapter) viewPager.getAdapter()).updateTopicData(topic, data);
                                    } catch (Exception e) {
                                        e.printStackTrace();
                                    }
                                }
                            } catch (Exception e) {
                                e.printStackTrace();
                            }
                        }
                        messages.clear();
                    }
                }
            } catch (Exception e) {
                e.printStackTrace();
            } finally {
                isProcessingMessages.set(false);
            }
        });
    }

    private void showAlert(String title, String message) {
        try {
            if (isActivityActive.get() && !isFinishing()) {
                runOnUiThread(() -> {
                    try {
                        // Tạo notification
                        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, CHANNEL_ID)
                            .setSmallIcon(R.drawable.ic_warning)
                            .setContentTitle(title)
                            .setContentText(message)
                            .setPriority(NotificationCompat.PRIORITY_HIGH)
                            .setAutoCancel(true)
                            .setVibrate(new long[]{0, 500, 200, 500})
                            .setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM));

                        // Thêm action mở app khi click vào notification
                        Intent intent = new Intent(this, MainActivity.class);
                        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                        PendingIntent pendingIntent = PendingIntent.getActivity(this, 0, intent, 
                            PendingIntent.FLAG_IMMUTABLE);
                        builder.setContentIntent(pendingIntent);

                        // Hiển thị notification
                        NotificationManagerCompat notificationManager = NotificationManagerCompat.from(this);
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) 
                                == PackageManager.PERMISSION_GRANTED) {
                                notificationManager.notify(NOTIFICATION_ID, builder.build());
                            }
                        } else {
                            notificationManager.notify(NOTIFICATION_ID, builder.build());
                        }
                        
                        // Phát âm thanh cảnh báo
                        playAlertSound();
                    } catch (Exception e) {
                        e.printStackTrace();
                    }
                });
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private void playAlertSound() {
        try {
            // Phát âm thanh cảnh báo
            android.media.ToneGenerator toneGen = new android.media.ToneGenerator(
                android.media.AudioManager.STREAM_ALARM, 100);
            toneGen.startTone(android.media.ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 2000);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    @Override
    protected void onDestroy() {
        try {
            // Đánh dấu activity không còn active
            isActivityActive.set(false);
            
            // Hủy thread background
            if (backgroundThread != null && backgroundThread.isAlive()) {
                backgroundThread.interrupt();
                backgroundThread = null;
            }

            // Xóa tất cả callback của handler
            if (mainHandler != null) {
                mainHandler.removeCallbacksAndMessages(null);
            }

            // Ẩn dialog loading
            hideLoading();

            // Ngắt kết nối MQTT
            if (mqttClient != null) {
                try {
                    if (mqttClient.isConnected()) {
                        mqttClient.disconnect();
                    }
                    mqttClient.close();
                } catch (MqttException e) {
                    e.printStackTrace();
                } finally {
                    mqttClient = null;
                }
            }

            // Xóa message queue
            synchronized (messageQueue) {
                messageQueue.clear();
            }

            // Giải phóng các tài nguyên khác
            if (adapter != null) {
                adapter = null;
            }
            if (viewPager != null) {
                viewPager.setAdapter(null);
                viewPager = null;
            }
            if (recyclerView != null) {
                recyclerView.setAdapter(null);
                recyclerView = null;
            }
        } catch (Exception e) {
            e.printStackTrace();
        } finally {
            super.onDestroy();
        }
    }

    private void showError(String message) {
        try {
            if (isActivityActive.get() && !isFinishing() && message != null) {
                runOnUiThread(() -> {
                    try {
                        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
                    } catch (Exception e) {
                        e.printStackTrace();
                    }
                });
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private void showLoading() {
        try {
            if (isActivityActive.get() && !isFinishing() && progressDialog != null && !progressDialog.isShowing()) {
                runOnUiThread(() -> {
                    try {
                        progressDialog.show();
                    } catch (Exception e) {
                        e.printStackTrace();
                    }
                });
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private void hideLoading() {
        try {
            if (isActivityActive.get() && !isFinishing() && progressDialog != null && progressDialog.isShowing()) {
                runOnUiThread(() -> {
                    try {
                        progressDialog.dismiss();
                    } catch (Exception e) {
                        e.printStackTrace();
                    }
                });
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private SSLSocketFactory getSSLSocketFactory() throws Exception {
        TrustManager[] trustAllCerts = new TrustManager[]{
            new X509TrustManager() {
                public X509Certificate[] getAcceptedIssuers() {
                    return new X509Certificate[0];
                }
                public void checkClientTrusted(X509Certificate[] certs, String authType) {
                }
                public void checkServerTrusted(X509Certificate[] certs, String authType) {
                }
            }
        };

        javax.net.ssl.SSLContext sslContext = javax.net.ssl.SSLContext.getInstance("TLS");
        sslContext.init(null, trustAllCerts, new java.security.SecureRandom());
        return sslContext.getSocketFactory();
    }

    private void showAddDeviceDialog() {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_add_device, null);
        builder.setView(dialogView);

        EditText etDeviceName = dialogView.findViewById(R.id.etDeviceName);
        EditText etTopic = dialogView.findViewById(R.id.etTopic);
        Button btnSave = dialogView.findViewById(R.id.btnSave);
        Button btnCancel = dialogView.findViewById(R.id.btnCancel);

        AlertDialog dialog = builder.create();

        btnSave.setOnClickListener(v -> {
            String deviceName = etDeviceName.getText().toString().trim();
            String topic = etTopic.getText().toString().trim();

            if (deviceName.isEmpty() || topic.isEmpty()) {
                Toast.makeText(this, "Vui lòng nhập đầy đủ thông tin", Toast.LENGTH_SHORT).show();
                return;
            }

            if (topics.contains(topic)) {
                Toast.makeText(this, "Topic đã tồn tại", Toast.LENGTH_SHORT).show();
                return;
            }

            deviceNames.add(deviceName);
            topics.add(topic);
            adapter.notifyItemInserted(deviceNames.size() - 1);

            saveDevices();

            updateEmptyState();

            try {
                if (mqttClient != null && mqttClient.isConnected()) {
                    mqttClient.subscribe(topic, 1);
                    setupViewPager();
                }
            } catch (MqttException e) {
                e.printStackTrace();
            }

            dialog.dismiss();
        });

        btnCancel.setOnClickListener(v -> dialog.dismiss());

        dialog.show();
    }

    private void updateEmptyState() {
        if (deviceNames.isEmpty()) {
            tvEmpty.setVisibility(View.VISIBLE);
            recyclerView.setVisibility(View.GONE);
        } else {
            tvEmpty.setVisibility(View.GONE);
            recyclerView.setVisibility(View.VISIBLE);
        }
    }

    @Override
    public void onDeviceClick(String deviceName, String topic) {
        layoutDeviceList.setVisibility(View.GONE);
        viewPager.setVisibility(View.VISIBLE);
        int position = topics.indexOf(topic);
        if (position != -1) {
            viewPager.setCurrentItem(position, false);
        }
    }

    @Override
    public void onMenuClick(String deviceName, String topic, View view) {
        PopupMenu popup = new PopupMenu(this, view);
        popup.getMenuInflater().inflate(R.menu.device_menu, popup.getMenu());

        popup.setOnMenuItemClickListener(item -> {
            int itemId = item.getItemId();
            if (itemId == R.id.menu_edit) {
                showEditDeviceDialog(deviceName, topic);
                return true;
            } else if (itemId == R.id.menu_delete) {
                showDeleteConfirmationDialog(deviceName, topic);
                return true;
            } else if (itemId == R.id.menu_threshold) {
                showThresholdSettingsDialog(deviceName, topic);
                return true;
            }
            return false;
        });

        popup.show();
    }

    private void showEditDeviceDialog(String oldDeviceName, String oldTopic) {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_edit_device, null);
        builder.setView(dialogView);

        EditText etDeviceName = dialogView.findViewById(R.id.etDeviceName);
        EditText etTopic = dialogView.findViewById(R.id.etTopic);
        Button btnSave = dialogView.findViewById(R.id.btnSave);
        Button btnCancel = dialogView.findViewById(R.id.btnCancel);

        etDeviceName.setText(oldDeviceName);
        etTopic.setText(oldTopic);

        AlertDialog dialog = builder.create();

        btnSave.setOnClickListener(v -> {
            String newDeviceName = etDeviceName.getText().toString().trim();
            String newTopic = etTopic.getText().toString().trim();

            if (newDeviceName.isEmpty() || newTopic.isEmpty()) {
                Toast.makeText(this, "Vui lòng nhập đầy đủ thông tin", Toast.LENGTH_SHORT).show();
                return;
            }

            if (!newTopic.equals(oldTopic) && topics.contains(newTopic)) {
                Toast.makeText(this, "Topic đã tồn tại", Toast.LENGTH_SHORT).show();
                return;
            }

            int position = topics.indexOf(oldTopic);
            if (position != -1) {
                deviceNames.set(position, newDeviceName);
                topics.set(position, newTopic);
                adapter.notifyItemChanged(position);
                
                if (viewPager.getVisibility() == View.VISIBLE) {
                    updateViewPagerData();
                }
                
                saveDevices();
            }

            dialog.dismiss();
        });

        btnCancel.setOnClickListener(v -> dialog.dismiss());

        dialog.show();
    }

    private void showDeleteConfirmationDialog(String deviceName, String topic) {
        new AlertDialog.Builder(this)
                .setTitle("Xóa thiết bị")
                .setMessage("Bạn có chắc chắn muốn xóa thiết bị này?")
                .setPositiveButton("Xóa", (dialog, which) -> {
                    int position = topics.indexOf(topic);
                    if (position != -1) {
                        deviceNames.remove(position);
                        topics.remove(position);
                        adapter.notifyItemRemoved(position);
                        updateEmptyState();
                        
                        SharedPreferences prefs = getSharedPreferences("DevicePrefs", MODE_PRIVATE);
                        SharedPreferences.Editor editor = prefs.edit();
                        
                        JSONArray devicesArray = new JSONArray();
                        JSONArray topicsArray = new JSONArray();
                        for (int i = 0; i < deviceNames.size(); i++) {
                            devicesArray.put(deviceNames.get(i));
                            topicsArray.put(topics.get(i));
                        }
                        editor.putString("saved_devices", devicesArray.toString());
                        editor.putString("saved_topics", topicsArray.toString());
                        
                        String savedThresholds = prefs.getString("saved_thresholds", "{}");
                        try {
                            JSONObject thresholdsJson = new JSONObject(savedThresholds);
                            thresholdsJson.remove(topic);
                            editor.putString("saved_thresholds", thresholdsJson.toString());
                        } catch (Exception e) {
                            e.printStackTrace();
                        }
                        
                        editor.apply();
                        
                        Intent serviceIntent = new Intent(this, BackgroundAlertService.class);
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            startForegroundService(serviceIntent);
                        } else {
                            startService(serviceIntent);
                        }
                        
                        Toast.makeText(this, "Đã xóa thiết bị", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Hủy", null)
                .show();
    }

    private void showThresholdSettingsDialog(String deviceName, String topic) {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_threshold_settings, null);
        builder.setView(dialogView);

        SeekBar seekBarAmbientTemp = dialogView.findViewById(R.id.seekBarAmbientTemp);
        SeekBar seekBarObjectTemp = dialogView.findViewById(R.id.seekBarObjectTemp);
        SeekBar seekBarCO = dialogView.findViewById(R.id.seekBarCO);
        TextView tvAmbientTempValue = dialogView.findViewById(R.id.tvAmbientTempValue);
        TextView tvObjectTempValue = dialogView.findViewById(R.id.tvObjectTempValue);
        TextView tvCOValue = dialogView.findViewById(R.id.tvCOValue);
        Button btnSave = dialogView.findViewById(R.id.btnSave);
        Button btnCancel = dialogView.findViewById(R.id.btnCancel);

        SharedPreferences prefs = getSharedPreferences("DevicePrefs", MODE_PRIVATE);
        String currentThresholds = prefs.getString("saved_thresholds", "{}");
        try {
            JSONObject jsonObject = new JSONObject(currentThresholds);
            if (jsonObject.has(topic)) {
                JSONObject topicThresholds = jsonObject.getJSONObject(topic);
                double ambientTempThreshold = topicThresholds.getDouble("ambient_temp");
                double objectTempThreshold = topicThresholds.getDouble("object_temp");
                double coThreshold = topicThresholds.getDouble("co_level");

                seekBarAmbientTemp.setProgress((int) (ambientTempThreshold - 20));
                seekBarObjectTemp.setProgress((int) (objectTempThreshold - 20));
                seekBarCO.setProgress((int) (coThreshold / 10));

                tvAmbientTempValue.setText(String.format("%.1f°C", ambientTempThreshold));
                tvObjectTempValue.setText(String.format("%.1f°C", objectTempThreshold));
                tvCOValue.setText(String.format("%d ppm", (int) coThreshold));
            }
        } catch (Exception e) {
            e.printStackTrace();
        }

        seekBarAmbientTemp.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                double value = progress + 20;
                tvAmbientTempValue.setText(String.format("%.1f°C", value));
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {}

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        seekBarObjectTemp.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                double value = progress + 20;
                tvObjectTempValue.setText(String.format("%.1f°C", value));
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {}

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        seekBarCO.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int value = progress * 10;
                tvCOValue.setText(String.format("%d ppm", value));
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {}

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        AlertDialog dialog = builder.create();

        btnSave.setOnClickListener(v -> {
            try {
                double ambientTempThreshold = seekBarAmbientTemp.getProgress() + 20.0;
                double objectTempThreshold = seekBarObjectTemp.getProgress() + 20.0;
                double coThreshold = seekBarCO.getProgress() * 10.0;

                SharedPreferences.Editor editor = prefs.edit();
                String savedThresholds = prefs.getString("saved_thresholds", "{}");
                JSONObject jsonObject = new JSONObject(savedThresholds);
                JSONObject topicThresholds = new JSONObject();
                topicThresholds.put("ambient_temp", ambientTempThreshold);
                topicThresholds.put("object_temp", objectTempThreshold);
                topicThresholds.put("co_level", coThreshold);
                jsonObject.put(topic, topicThresholds);
                editor.putString("saved_thresholds", jsonObject.toString());
                editor.apply();

                JSONObject thresholdData = new JSONObject();
                thresholdData.put("nguong_nhiet_do_moi_truong", ambientTempThreshold);
                thresholdData.put("nguong_nhiet_do_doi_tuong", objectTempThreshold);
                thresholdData.put("nguong_nong_do_co", coThreshold);

                String thresholdTopic = topic + "_threshold";
                if (mqttClient != null && mqttClient.isConnected()) {
                    mqttClient.publish(thresholdTopic, new MqttMessage(thresholdData.toString().getBytes()));
                }

                Toast.makeText(this, "Đã lưu và gửi ngưỡng cảnh báo", Toast.LENGTH_SHORT).show();
                dialog.dismiss();
            } catch (Exception e) {
                e.printStackTrace();
                Toast.makeText(this, "Lỗi khi lưu ngưỡng cảnh báo", Toast.LENGTH_SHORT).show();
            }
        });

        btnCancel.setOnClickListener(v -> dialog.dismiss());

        dialog.show();
    }

    private void setupViewPager() {
        Map<String, String> deviceNamesMap = new HashMap<>();
        for (int i = 0; i < deviceNames.size(); i++) {
            deviceNamesMap.put(topics.get(i), deviceNames.get(i));
        }

        TopicPagerAdapter adapter = new TopicPagerAdapter(this, topics, deviceNamesMap, new TopicPagerAdapter.OnTopicActionListener() {
            @Override
            public void onTopicDeleted(String topic) {
                int position = topics.indexOf(topic);
                if (position != -1) {
                    deviceNames.remove(position);
                    topics.remove(position);
                    updateEmptyState();
                    saveDevices();
                }
            }

            @Override
            public void onTopicEdited(String oldTopic, String newTopic, String newDeviceName) {
                int position = topics.indexOf(oldTopic);
                if (position != -1) {
                    deviceNames.set(position, newDeviceName);
                    topics.set(position, newTopic);
                    saveDevices();
                }
            }
        }, this::showThresholdSettings);
        viewPager.setAdapter(adapter);
        
        viewPager.setUserInputEnabled(false);
    }

    private void updateViewPagerData() {
        if (viewPager.getAdapter() instanceof TopicPagerAdapter) {
            TopicPagerAdapter adapter = (TopicPagerAdapter) viewPager.getAdapter();
            Map<String, String> deviceNamesMap = new HashMap<>();
            for (int i = 0; i < deviceNames.size(); i++) {
                deviceNamesMap.put(topics.get(i), deviceNames.get(i));
            }
            adapter.updateDeviceNames(deviceNamesMap);
            adapter.notifyDataSetChanged();
        }
    }

    @Override
    public void onBackPressed() {
        if (viewPager.getVisibility() == View.VISIBLE) {
            viewPager.setVisibility(View.GONE);
            layoutDeviceList.setVisibility(View.VISIBLE);
        } else {
            super.onBackPressed();
        }
    }

    public void publishThreshold(String topic, String message) {
        try {
            if (mqttClient != null && mqttClient.isConnected()) {
                mqttClient.publish(topic, new MqttMessage(message.getBytes()));
            }
        } catch (MqttException e) {
            e.printStackTrace();
            Toast.makeText(this, "Lỗi khi gửi ngưỡng cảnh báo", Toast.LENGTH_SHORT).show();
        }
    }

    private void loadSavedDevices() {
        try {
            // Đọc dữ liệu đã lưu từ SharedPreferences
            SharedPreferences prefs = getSharedPreferences("DevicePrefs", MODE_PRIVATE);
            String savedDevices = prefs.getString("saved_devices", "[]");
            String savedTopics = prefs.getString("saved_topics", "[]");
            
            JSONArray devicesArray = new JSONArray(savedDevices);
            JSONArray topicsArray = new JSONArray(savedTopics);
            
            deviceNames.clear();
            topics.clear();
            
            // Khôi phục danh sách thiết bị
            for (int i = 0; i < devicesArray.length(); i++) {
                deviceNames.add(devicesArray.getString(i));
            }
            
            // Khôi phục danh sách topics
            for (int i = 0; i < topicsArray.length(); i++) {
                topics.add(topicsArray.getString(i));
            }
            
            runOnUiThread(() -> {
                // Cập nhật adapter sau khi load dữ liệu
                if (adapter != null) {
                    adapter.notifyDataSetChanged();
                }
                updateEmptyState();
            });
        } catch (Exception e) {
            e.printStackTrace();
            // Xóa dữ liệu lỗi
            SharedPreferences prefs = getSharedPreferences("DevicePrefs", MODE_PRIVATE);
            SharedPreferences.Editor editor = prefs.edit();
            editor.clear();
            editor.apply();
            
            // Khởi tạo lại danh sách
            deviceNames.clear();
            topics.clear();
        }
    }

    private void saveDevices() {
        // Lưu danh sách thiết bị và topics vào SharedPreferences
        SharedPreferences prefs = getSharedPreferences("DevicePrefs", MODE_PRIVATE);
        SharedPreferences.Editor editor = prefs.edit();
        
        try {
            JSONArray devicesArray = new JSONArray();
            JSONArray topicsArray = new JSONArray();
            
            for (String device : deviceNames) {
                devicesArray.put(device);
            }
            
            for (String topic : topics) {
                topicsArray.put(topic);
            }
            
            editor.putString("saved_devices", devicesArray.toString());
            editor.putString("saved_topics", topicsArray.toString());
            editor.apply();
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        try {
            // Lưu trạng thái hiện tại
            saveDevices();
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        isActivityActive.set(true);
        
        try {
            // Kiểm tra và kết nối lại MQTT nếu cần
            if (mqttClient != null && !mqttClient.isConnected()) {
                mqttClient.reconnect();
            }
        } catch (Exception e) {
            e.printStackTrace();
            // Thử kết nối lại từ đầu nếu reconnect thất bại
            connectMqtt();
        }
    }

    private void subscribeToTopics() {
        // Đăng ký các topic an toàn hơn
        if (topics != null) {
            for (String topic : topics) {
                if (topic != null && !topic.isEmpty()) {
                    try {
                        mqttClient.subscribe(topic, 1);
                    } catch (MqttException e) {
                        e.printStackTrace();
                    }
                }
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 1) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                // Khởi động lại service khi được cấp quyền
                Intent serviceIntent = new Intent(this, BackgroundAlertService.class);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(serviceIntent);
                } else {
                    startService(serviceIntent);
                }
            }
        }
    }

    private void startBackgroundService() {
        try {
            // Khởi động service cảnh báo nền
            Intent serviceIntent = new Intent(this, BackgroundAlertService.class);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(serviceIntent);
            } else {
                startService(serviceIntent);
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}