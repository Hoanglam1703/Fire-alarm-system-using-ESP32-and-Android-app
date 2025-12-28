package com.example.apptest;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.PopupMenu;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken;
import org.eclipse.paho.client.mqttv3.MqttCallback;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.Map;

public class DeviceDetailActivity extends AppCompatActivity {
    private static final String BROKER = "ssl://e40504b21fae4aac951e4629983f2823.s1.eu.hivemq.cloud:8883";
    private static final String USERNAME = "rainychameleon5";
    private static final String PASSWORD = "Khongnho5@";
    private static final double TEMPERATURE_THRESHOLD = 35.0;
    private static final int CO_THRESHOLD = 100;
    private static final String PREF_NAME = "DevicePrefs";
    private static final String KEY_THRESHOLDS = "saved_thresholds";

    private TextView tvDeviceName;
    private TextView tvCoLevel;
    private TextView tvAnalog;
    private TextView tvTemp1;
    private TextView tvTemp2;
    private TextView tvLocation;
    private ImageButton btnMenu;
    private ImageButton btnMap;
    private String topic;
    private String googleMapsLink;
    private MqttClient mqttClient;
    private Handler handler;
    private Map<String, Double> thresholds;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.item_topic_detail);

        // Lấy thông tin từ intent
        String deviceName = getIntent().getStringExtra("deviceName");
        topic = getIntent().getStringExtra("topic");

        // Khởi tạo views
        tvDeviceName = findViewById(R.id.tvTopicName);
        tvCoLevel = findViewById(R.id.tvCoLevel);
        tvAnalog = findViewById(R.id.tvAnalog);
        tvTemp1 = findViewById(R.id.tvTemp1);
        tvTemp2 = findViewById(R.id.tvTemp2);
        tvLocation = findViewById(R.id.tvLocation);
        btnMenu = findViewById(R.id.btnMenu);
        btnMap = findViewById(R.id.btnViewMap);

        // Hiển thị tên thiết bị
        tvDeviceName.setText(deviceName);

        // Khởi tạo handler
        handler = new Handler();

        // Khởi tạo thresholds
        thresholds = new HashMap<>();
        loadThresholds();

        // Xử lý sự kiện click vào menu
        btnMenu.setOnClickListener(v -> showDeviceMenu(v));

        // Xử lý sự kiện click vào nút bản đồ
        btnMap.setOnClickListener(v -> {
            if (googleMapsLink != null && !googleMapsLink.isEmpty()) {
                Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(googleMapsLink));
                startActivity(intent);
            } else {
                Toast.makeText(this, "Không có thông tin vị trí", Toast.LENGTH_SHORT).show();
            }
        });

        // Kết nối MQTT
        connectMqtt();
    }

    private void loadThresholds() {
        SharedPreferences prefs = getSharedPreferences(PREF_NAME, MODE_PRIVATE);
        String thresholdsJson = prefs.getString(KEY_THRESHOLDS, "{}");
        try {
            JSONObject jsonObject = new JSONObject(thresholdsJson);
            if (jsonObject.has(topic)) {
                JSONObject topicThresholds = jsonObject.getJSONObject(topic);
                thresholds.put("ambient_temp", topicThresholds.getDouble("ambient_temp"));
                thresholds.put("object_temp", topicThresholds.getDouble("object_temp"));
                thresholds.put("co_level", topicThresholds.getDouble("co_level"));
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
                            mqttClient.subscribe(topic, 1);
                        } catch (MqttException e) {
                            e.printStackTrace();
                        }
                    });
                }

                @Override
                public void messageArrived(String topic, MqttMessage message) {
                    handler.post(() -> {
                        try {
                            processMessage(message);
                        } catch (Exception e) {
                            e.printStackTrace();
                        }
                    });
                }

                @Override
                public void deliveryComplete(IMqttDeliveryToken token) {}
            });

            mqttClient.connect(options);
            mqttClient.subscribe(topic, 1);
        } catch (MqttException e) {
            e.printStackTrace();
        }
    }

    private void processMessage(MqttMessage message) {
        try {
            String payload = new String(message.getPayload());
            JSONObject jsonObject = new JSONObject(payload);

            // Cập nhật UI với dữ liệu mới
            if (jsonObject.has("ambient_temp")) {
                double temp = jsonObject.getDouble("ambient_temp");
                tvTemp1.setText(String.format("Nhiệt độ môi trường: %.1f °C", temp));
            }
            if (jsonObject.has("object_temp")) {
                double temp = jsonObject.getDouble("object_temp");
                tvTemp2.setText(String.format("Nhiệt độ đối tượng: %.1f °C", temp));
            }
            if (jsonObject.has("co_level")) {
                int co = jsonObject.getInt("co_level");
                tvCoLevel.setText(String.format("Nồng độ CO: %d ppm", co));
            }
            if (jsonObject.has("analog")) {
                int analog = jsonObject.getInt("analog");
                tvAnalog.setText(String.format("Giá trị Analog: %d", analog));
            }
            if (jsonObject.has("latitude") && jsonObject.has("longitude")) {
                double latitude = jsonObject.getDouble("latitude");
                double longitude = jsonObject.getDouble("longitude");
                tvLocation.setText(String.format("Vị trí: %.6f, %.6f", latitude, longitude));
                
                if (jsonObject.has("google_maps_link")) {
                    googleMapsLink = jsonObject.getString("google_maps_link");
                    btnMap.setVisibility(View.VISIBLE);
                } else {
                    googleMapsLink = null;
                    btnMap.setVisibility(View.GONE);
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private void showDeviceMenu(View view) {
        PopupMenu popup = new PopupMenu(this, view);
        popup.getMenuInflater().inflate(R.menu.device_detail_menu, popup.getMenu());

        popup.setOnMenuItemClickListener(item -> {
            int itemId = item.getItemId();
            if (itemId == R.id.menu_threshold) {
                showThresholdSettingsDialog();
                return true;
            }
            return false;
        });

        popup.show();
    }

    private void showThresholdSettingsDialog() {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_threshold_settings, null);
        builder.setView(dialogView);

        // Lấy các view từ dialog
        SeekBar seekBarAmbientTemp = dialogView.findViewById(R.id.seekBarAmbientTemp);
        SeekBar seekBarObjectTemp = dialogView.findViewById(R.id.seekBarObjectTemp);
        SeekBar seekBarCO = dialogView.findViewById(R.id.seekBarCO);
        TextView tvAmbientTempValue = dialogView.findViewById(R.id.tvAmbientTempValue);
        TextView tvObjectTempValue = dialogView.findViewById(R.id.tvObjectTempValue);
        TextView tvCOValue = dialogView.findViewById(R.id.tvCOValue);
        Button btnSave = dialogView.findViewById(R.id.btnSave);
        Button btnCancel = dialogView.findViewById(R.id.btnCancel);

        // Lấy ngưỡng hiện tại
        double ambientTempThreshold = thresholds.getOrDefault("ambient_temp", TEMPERATURE_THRESHOLD);
        double objectTempThreshold = thresholds.getOrDefault("object_temp", TEMPERATURE_THRESHOLD);
        double coThreshold = thresholds.getOrDefault("co_level", (double) CO_THRESHOLD);

        // Thiết lập giá trị ban đầu cho các SeekBar
        seekBarAmbientTemp.setProgress((int) (ambientTempThreshold - 20));
        seekBarObjectTemp.setProgress((int) (objectTempThreshold - 20));
        seekBarCO.setProgress((int) (coThreshold / 10));

        // Hiển thị giá trị hiện tại
        tvAmbientTempValue.setText(String.format("%.1f°C", ambientTempThreshold));
        tvObjectTempValue.setText(String.format("%.1f°C", objectTempThreshold));
        tvCOValue.setText(String.format("%d ppm", (int) coThreshold));

        // Xử lý sự kiện thay đổi giá trị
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

        // Tạo dialog
        AlertDialog dialog = builder.create();

        // Xử lý nút Save
        btnSave.setOnClickListener(v -> {
            // Lưu giá trị mới
            thresholds.put("ambient_temp", seekBarAmbientTemp.getProgress() + 20.0);
            thresholds.put("object_temp", seekBarObjectTemp.getProgress() + 20.0);
            thresholds.put("co_level", seekBarCO.getProgress() * 10.0);

            // Lưu vào SharedPreferences
            saveThresholds();

            Toast.makeText(this, "Đã lưu ngưỡng cảnh báo", Toast.LENGTH_SHORT).show();
            dialog.dismiss();
        });

        // Xử lý nút Cancel
        btnCancel.setOnClickListener(v -> dialog.dismiss());

        dialog.show();
    }

    private void saveThresholds() {
        SharedPreferences prefs = getSharedPreferences(PREF_NAME, MODE_PRIVATE);
        try {
            String thresholdsJson = prefs.getString(KEY_THRESHOLDS, "{}");
            JSONObject jsonObject = new JSONObject(thresholdsJson);
            JSONObject topicThresholds = new JSONObject();
            topicThresholds.put("ambient_temp", thresholds.get("ambient_temp"));
            topicThresholds.put("object_temp", thresholds.get("object_temp"));
            topicThresholds.put("co_level", thresholds.get("co_level"));
            jsonObject.put(topic, topicThresholds);
            prefs.edit().putString(KEY_THRESHOLDS, jsonObject.toString()).apply();
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    @Override
    protected void onDestroy() {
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