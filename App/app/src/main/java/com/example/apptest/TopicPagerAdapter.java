package com.example.apptest;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Handler;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.PopupMenu;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import org.json.JSONObject;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class TopicPagerAdapter extends RecyclerView.Adapter<TopicPagerAdapter.TopicViewHolder> {
    private List<String> topics;
    private Map<String, Map<String, String>> topicData = new HashMap<>();
    private Map<String, String> deviceNames = new HashMap<>();
    private Context context;
    private OnTopicActionListener listener;
    private Handler handler;
    private MainActivity.ThresholdSettingsListener thresholdSettingsListener;

    public interface OnTopicActionListener {
        void onTopicDeleted(String topic);
        void onTopicEdited(String oldTopic, String newTopic, String newDeviceName);
    }

    public TopicPagerAdapter(Context context, List<String> topics, Map<String, String> deviceNames, OnTopicActionListener listener, MainActivity.ThresholdSettingsListener thresholdSettingsListener) {
        this.context = context;
        this.topics = topics;
        this.deviceNames = deviceNames;
        this.listener = listener;
        this.handler = new Handler();
        this.thresholdSettingsListener = thresholdSettingsListener;
    }

    @NonNull
    @Override
    public TopicViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_topic_detail, parent, false);
        return new TopicViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull TopicViewHolder holder, int position) {
        String topic = topics.get(position);
        holder.tvTopicName.setText(deviceNames.getOrDefault(topic, topic));



        Map<String, String> data = topicData.get(topic);
        if (data != null) {
            // Hiển thị thông tin CO và Analog nếu có
            String coLevel = data.get("co_level");
            String analog = data.get("analog");
            String temp1 = data.get("temp1");
            String temp2 = data.get("temp2");
            String latitude = data.get("latitude");
            String longitude = data.get("longitude");
            String googleMapsLink = data.get("google_maps_link");

            // Lấy ngưỡng từ SharedPreferences
            SharedPreferences prefs = context.getSharedPreferences("DevicePrefs", Context.MODE_PRIVATE);
            String thresholdsJson = prefs.getString("saved_thresholds", "{}");
            try {
                JSONObject thresholds = new JSONObject(thresholdsJson);
                JSONObject topicThresholds = thresholds.optJSONObject(topic);

                // Hiển thị CO level nếu có
                if (coLevel != null) {
                    double coValue = Double.parseDouble(coLevel);
                    double coThreshold = topicThresholds != null ? topicThresholds.optDouble("co_level", 100) : 100;
                    if (coValue > coThreshold) {
                        holder.tvCoLevel.setText("Nồng độ CO: " + coLevel + " ppm ⚠️");
                    } else {
                        holder.tvCoLevel.setText("Nồng độ CO: " + coLevel + " ppm");
                    }
                } else {
                    holder.tvCoLevel.setText("Nồng độ CO: -- ppm");
                }

                // Hiển thị nhiệt độ môi trường nếu có
                if (temp1 != null) {
                    try {
                        double temp = Double.parseDouble(temp1);
                        double ambientTempThreshold = topicThresholds != null ? topicThresholds.optDouble("ambient_temp", 30) : 30;
                        if (temp > ambientTempThreshold) {
                            holder.tvTemp1.setText(String.format("Nhiệt độ môi trường: %.1f °C ⚠️", temp));
                        } else {
                            holder.tvTemp1.setText(String.format("Nhiệt độ môi trường: %.1f °C", temp));
                        }
                    } catch (NumberFormatException e) {
                        holder.tvTemp1.setText("Nhiệt độ môi trường: -- °C");
                    }
                } else {
                    holder.tvTemp1.setText("Nhiệt độ môi trường: -- °C");
                }

                // Hiển thị nhiệt độ đối tượng nếu có
                if (temp2 != null) {
                    try {
                        double temp = Double.parseDouble(temp2);
                        double objectTempThreshold = topicThresholds != null ? topicThresholds.optDouble("object_temp", 30) : 30;
                        if (temp > objectTempThreshold) {
                            holder.tvTemp2.setText(String.format("Nhiệt độ đối tượng: %.1f °C ⚠️", temp));
                        } else {
                            holder.tvTemp2.setText(String.format("Nhiệt độ đối tượng: %.1f °C", temp));
                        }
                    } catch (NumberFormatException e) {
                        holder.tvTemp2.setText("Nhiệt độ đối tượng: -- °C");
                    }
                } else {
                    holder.tvTemp2.setText("Nhiệt độ đối tượng: -- °C");
                }

            } catch (Exception e) {
                e.printStackTrace();
            }

            // Hiển thị Analog nếu có
            if (analog != null) {
                holder.tvAnalog.setText("Giá trị Analog: " + analog);
            } else {
                holder.tvAnalog.setText("Giá trị Analog: --");
            }

            // Hiển thị thông tin vị trí nếu có
            if (latitude != null && longitude != null) {
                try {
                    double lat = Double.parseDouble(latitude.replaceAll("\\s+", "").replace(",", "."));
                    double lng = Double.parseDouble(longitude.replaceAll("\\s+", "").replace(",", "."));
                    holder.tvLocation.setText(String.format("Vĩ độ: %.6f, Kinh độ: %.6f", lat, lng));

                    holder.btnViewMap.setOnClickListener(v -> {
                        try {
                            if (googleMapsLink != null && !googleMapsLink.isEmpty()) {
                                Intent browserIntent = new Intent(Intent.ACTION_VIEW, Uri.parse(googleMapsLink));
                                context.startActivity(browserIntent);
                            } else {
                                String uri = String.format("geo:%.6f,%.6f?q=%.6f,%.6f", lat, lng, lat, lng);
                                Intent mapIntent = new Intent(Intent.ACTION_VIEW, Uri.parse(uri));
                                if (mapIntent.resolveActivity(context.getPackageManager()) != null) {
                                    context.startActivity(mapIntent);
                                } else {
                                    String browserUri = String.format("https://www.google.com/maps/search/?api=1&query=%.6f,%.6f", lat, lng);
                                    Intent fallbackIntent = new Intent(Intent.ACTION_VIEW, Uri.parse(browserUri));
                                    context.startActivity(fallbackIntent);
                                }
                            }
                        } catch (Exception e) {
                            Toast.makeText(context, "Không thể mở bản đồ: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                        }
                    });
                } catch (NumberFormatException e) {
                    holder.tvLocation.setText("--");
                    holder.btnViewMap.setOnClickListener(null);
                }
            } else {
                holder.tvLocation.setText("--");
                holder.btnViewMap.setOnClickListener(null);
            }
        } else {
            // Hiển thị giá trị mặc định khi chưa có dữ liệu
            holder.tvCoLevel.setText("Nồng độ CO: -- ppm");
            holder.tvAnalog.setText("Giá trị Analog: --");
            holder.tvTemp1.setText("Nhiệt độ môi trường: -- °C");
            holder.tvTemp2.setText("Nhiệt độ đối tượng: -- °C");
            holder.tvLocation.setText("--");
            holder.btnViewMap.setOnClickListener(null);
        }

        // Xử lý sự kiện nhấn vào nút menu
        setupMenuButton(holder.itemView, topic);

        holder.btnThreshold.setOnClickListener(v -> {
            if (thresholdSettingsListener != null) {
                thresholdSettingsListener.onShowThresholdSettings("Device " + (position + 1), topic);
            }
        });
    }

    private void setupMenuButton(View view, String topic) {
        ImageButton btnMenu = view.findViewById(R.id.btnMenu);
        btnMenu.setOnClickListener(v -> {
            PopupMenu popup = new PopupMenu(context, v);
            popup.getMenuInflater().inflate(R.menu.device_detail_menu, popup.getMenu());

            popup.setOnMenuItemClickListener(item -> {
                int itemId = item.getItemId();
                if (itemId == R.id.menu_threshold) {
                    showThresholdSettingsDialog(topic);
                    return true;
                }
                return false;
            });

            popup.show();
        });
    }

    private void showThresholdSettingsDialog(String topic) {
        AlertDialog.Builder builder = new AlertDialog.Builder(context);
        View dialogView = LayoutInflater.from(context).inflate(R.layout.dialog_threshold_settings, null);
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

        // Lấy ngưỡng hiện tại từ SharedPreferences
        SharedPreferences prefs = context.getSharedPreferences("DevicePrefs", Context.MODE_PRIVATE);
        String currentThresholds = prefs.getString("saved_thresholds", "{}");
        try {
            JSONObject jsonObject = new JSONObject(currentThresholds);
            if (jsonObject.has(topic)) {
                JSONObject topicThresholds = jsonObject.getJSONObject(topic);
                double ambientTempThreshold = topicThresholds.getDouble("ambient_temp");
                double objectTempThreshold = topicThresholds.getDouble("object_temp");
                double coThreshold = topicThresholds.getDouble("co_level");

                // Thiết lập giá trị ban đầu cho các SeekBar
                seekBarAmbientTemp.setProgress((int) (ambientTempThreshold - 20));
                seekBarObjectTemp.setProgress((int) (objectTempThreshold - 20));
                seekBarCO.setProgress((int) (coThreshold / 10));

                // Hiển thị giá trị hiện tại
                tvAmbientTempValue.setText(String.format("%.1f°C", ambientTempThreshold));
                tvObjectTempValue.setText(String.format("%.1f°C", objectTempThreshold));
                tvCOValue.setText(String.format("%d ppm", (int) coThreshold));
            }
        } catch (Exception e) {
            e.printStackTrace();
        }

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
            try {
                // Lấy giá trị mới
                double ambientTempThreshold = seekBarAmbientTemp.getProgress() + 20.0;
                double objectTempThreshold = seekBarObjectTemp.getProgress() + 20.0;
                double coThreshold = seekBarCO.getProgress() * 10.0;

                // Lưu vào SharedPreferences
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

                // Gửi ngưỡng lên server
                JSONObject thresholdData = new JSONObject();
                thresholdData.put("nguong_nhiet_do_moi_truong", ambientTempThreshold);
                thresholdData.put("nguong_nhiet_do_doi_tuong", objectTempThreshold);
                thresholdData.put("nguong_nong_do_co", coThreshold);

                // Tạo topic để gửi ngưỡng (thêm _threshold vào cuối topic)
                String thresholdTopic = topic;
                if (context instanceof MainActivity) {
                    ((MainActivity) context).publishThreshold(thresholdTopic, thresholdData.toString());
                }

                Toast.makeText(context, "Đã lưu và gửi ngưỡng cảnh báo", Toast.LENGTH_SHORT).show();
                dialog.dismiss();
            } catch (Exception e) {
                e.printStackTrace();
                Toast.makeText(context, "Lỗi khi lưu ngưỡng cảnh báo", Toast.LENGTH_SHORT).show();
            }
        });

        // Xử lý nút Cancel
        btnCancel.setOnClickListener(v -> dialog.dismiss());

        dialog.show();
    }

    private void showEditDialog(String topic) {
        AlertDialog.Builder builder = new AlertDialog.Builder(context);
        View dialogView = LayoutInflater.from(context).inflate(R.layout.dialog_add_device, null);
        builder.setView(dialogView);

        EditText etDeviceName = dialogView.findViewById(R.id.etDeviceName);
        EditText etTopic = dialogView.findViewById(R.id.etTopic);

        // Đặt giá trị hiện tại
        etDeviceName.setText(deviceNames.getOrDefault(topic, ""));
        etTopic.setText(topic);

        builder.setTitle("Sửa topic")
                .setPositiveButton("Lưu", (dialog, which) -> {
                    String newDeviceName = etDeviceName.getText().toString().trim();
                    String newTopic = etTopic.getText().toString().trim();

                    if (newDeviceName.isEmpty() || newTopic.isEmpty()) {
                        Toast.makeText(context, "Vui lòng nhập đầy đủ thông tin", Toast.LENGTH_SHORT).show();
                        return;
                    }

                    if (!newTopic.equals(topic) && topics.contains(newTopic)) {
                        Toast.makeText(context, "Topic đã tồn tại", Toast.LENGTH_SHORT).show();
                        return;
                    }

                    if (listener != null) {
                        listener.onTopicEdited(topic, newTopic, newDeviceName);
                    }
                })
                .setNegativeButton("Hủy", null);

        builder.create().show();
    }

    private void showDeleteDialog(String topic) {
        new AlertDialog.Builder(context)
                .setTitle("Xóa topic")
                .setMessage("Bạn có chắc chắn muốn xóa topic này?")
                .setPositiveButton("Xóa", (dialog, which) -> {
                    if (listener != null) {
                        listener.onTopicDeleted(topic);
                    }
                })
                .setNegativeButton("Hủy", null)
                .show();
    }

    @Override
    public int getItemCount() {
        return topics.size();
    }

    public void updateDeviceNames(Map<String, String> newDeviceNames) {
        this.deviceNames = newDeviceNames;
    }

    public void updateTopics(List<String> newTopics) {
        this.topics = newTopics;
        notifyDataSetChanged();
    }

    public void updateTopicData(String topic, Map<String, String> data) {
        topicData.put(topic, data);
        int position = topics.indexOf(topic);
        if (position != -1) {
            notifyItemChanged(position);
        }
    }

    private void showAlert(String title, String message) {
        new AlertDialog.Builder(context)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("OK", null)
                .show();
    }

    static class TopicViewHolder extends RecyclerView.ViewHolder {
        TextView tvTopicName;
        TextView tvCoLevel;
        TextView tvAnalog;
        TextView tvTemp1;
        TextView tvTemp2;
        TextView tvLocation;
        ImageButton btnMenu;
        ImageButton btnViewMap;
        ImageButton btnThreshold;

        public TopicViewHolder(@NonNull View itemView) {
            super(itemView);
            tvTopicName = itemView.findViewById(R.id.tvTopicName);
            tvCoLevel = itemView.findViewById(R.id.tvCoLevel);
            tvAnalog = itemView.findViewById(R.id.tvAnalog);
            tvTemp1 = itemView.findViewById(R.id.tvTemp1);
            tvTemp2 = itemView.findViewById(R.id.tvTemp2);
            tvLocation = itemView.findViewById(R.id.tvLocation);
            btnMenu = itemView.findViewById(R.id.btnMenu);
            btnViewMap = itemView.findViewById(R.id.btnViewMap);
            btnThreshold = itemView.findViewById(R.id.btnThreshold);
        }
    }
}