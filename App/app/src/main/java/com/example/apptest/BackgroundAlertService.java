package com.example.apptest;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import androidx.core.app.NotificationCompat;

import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken;
import org.eclipse.paho.client.mqttv3.MqttCallback;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

public class BackgroundAlertService extends Service {
    private static final String CHANNEL_ID = "AlertChannel";
    private static final int NOTIFICATION_ID = 1;
    private static final String BROKER = "ssl://e40504b21fae4aac951e4629983f2823.s1.eu.hivemq.cloud:8883";
    private static final String USERNAME = "rainychameleon5";
    private static final String PASSWORD = "Khongnho5@";

    private MqttClient mqttClient;
    private Handler handler;
    private List<String> topics;
    private NotificationManager notificationManager;

    @Override
    public void onCreate() {
        super.onCreate();
        handler = new Handler(Looper.getMainLooper());
        topics = new ArrayList<>();
        notificationManager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        createNotificationChannel();
        loadTopics();
        connectMqtt();
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "Cảnh báo",
                    NotificationManager.IMPORTANCE_HIGH
            );
            channel.setDescription("Kênh thông báo cảnh báo");
            notificationManager.createNotificationChannel(channel);
        }
    }

    private void loadTopics() {
        SharedPreferences prefs = getSharedPreferences("DevicePrefs", MODE_PRIVATE);
        String savedTopics = prefs.getString("saved_topics", "[]");
        try {
            org.json.JSONArray topicsArray = new org.json.JSONArray(savedTopics);
            topics.clear();
            for (int i = 0; i < topicsArray.length(); i++) {
                topics.add(topicsArray.getString(i));
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private void connectMqtt() {
        try {
            mqttClient = new MqttClient(BROKER, MqttClient.generateClientId(), new MemoryPersistence());
            MqttConnectOptions options = new MqttConnectOptions();
            options.setUserName(USERNAME);
            options.setPassword(PASSWORD.toCharArray());
            options.setCleanSession(true);
            options.setAutomaticReconnect(true);
            options.setConnectionTimeout(30);
            options.setMaxInflight(10);
            options.setMqttVersion(MqttConnectOptions.MQTT_VERSION_3_1_1);
            options.setKeepAliveInterval(60);

            mqttClient.setCallback(new MqttCallback() {
                @Override
                public void connectionLost(Throwable cause) {
                    handler.post(() -> {
                        try {
                            mqttClient.connect(options);
                        } catch (MqttException e) {
                            e.printStackTrace();
                        }
                    });
                }

                @Override
                public void messageArrived(String topic, MqttMessage message) {
                    handler.post(() -> {
                        try {
                            String payload = new String(message.getPayload());
                            JSONObject jsonObject = new JSONObject(payload);
                            checkThresholds(topic, jsonObject);
                        } catch (Exception e) {
                            e.printStackTrace();
                        }
                    });
                }

                @Override
                public void deliveryComplete(IMqttDeliveryToken token) {}
            });

            mqttClient.connect(options);

            // Đăng ký các topic
            for (String topic : topics) {
                mqttClient.subscribe(topic, 1);
            }
        } catch (MqttException e) {
            e.printStackTrace();
        }
    }

    private void checkThresholds(String topic, JSONObject data) {
        SharedPreferences prefs = getSharedPreferences("DevicePrefs", MODE_PRIVATE);
        String thresholdsJson = prefs.getString("saved_thresholds", "{}");
        try {
            JSONObject thresholds = new JSONObject(thresholdsJson);
            JSONObject topicThresholds = thresholds.optJSONObject(topic);
            if (topicThresholds == null) return;

            StringBuilder alertMessage = new StringBuilder();

            // Kiểm tra CO
            if (data.has("co_level")) {
                double coValue = data.getDouble("co_level");
                double coThreshold = topicThresholds.optDouble("co_level", 100);
                if (coValue > coThreshold) {
                    alertMessage.append("Nồng độ CO vượt ngưỡng: ").append(coValue).append(" ppm\n");
                }
            }

            // Kiểm tra nhiệt độ môi trường
            if (data.has("ambient_temp")) {
                double temp = data.getDouble("ambient_temp");
                double ambientTempThreshold = topicThresholds.optDouble("ambient_temp", 30);
                if (temp > ambientTempThreshold) {
                    alertMessage.append("Nhiệt độ môi trường vượt ngưỡng: ").append(temp).append("°C\n");
                }
            }

            // Kiểm tra nhiệt độ đối tượng
            if (data.has("object_temp")) {
                double temp = data.getDouble("object_temp");
                double objectTempThreshold = topicThresholds.optDouble("object_temp", 30);
                if (temp > objectTempThreshold) {
                    alertMessage.append("Nhiệt độ đối tượng vượt ngưỡng: ").append(temp).append("°C\n");
                }
            }

            // Nếu có cảnh báo, hiển thị thông báo
            if (alertMessage.length() > 0) {
                showNotification(topic, alertMessage.toString());
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private void showNotification(String topic, String message) {
        Intent intent = new Intent(this, MainActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        PendingIntent pendingIntent = PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE);

        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_warning)
                .setContentTitle("Cảnh báo - " + topic)
                .setContentText(message)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent);

        notificationManager.notify(NOTIFICATION_ID, builder.build());
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        try {
            if (mqttClient != null && mqttClient.isConnected()) {
                mqttClient.disconnect();
            }
        } catch (MqttException e) {
            e.printStackTrace();
        }
        super.onDestroy();
    }
} 