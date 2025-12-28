/************************************************************
 * Mo ta:
 *  - Chuong trinh chay tren ESP32
 *  - Tich hop WiFi, MQTT, GPS, SIM A7680C
 *  - Doc cam bien nhiet do, khi gas
 *  - Gui du lieu len server va canh bao bang SMS
 ************************************************************/

#include <WiFi.h>                 // Thu vien WiFi cho ESP32
#include <ArduinoJson.h>          // Thu vien xu ly JSON
#include <PubSubClient.h>         // Thu vien MQTT
#include <WiFiClientSecure.h>     // WiFi client bao mat (TLS/SSL)
#include <Wire.h>                 // Thu vien I2C
#include <Adafruit_MLX90614.h>    // Thu vien cam bien nhiet do hong ngoai MLX90614
#include <HardwareSerial.h>       // Thu vien UART cho ESP32


// Su dung UART2 cho module SIM A7680C
HardwareSerial A7680C(2);

#define A7680C_TX 4   // TX ESP32 -> RX A7680C
#define A7680C_RX 5   // RX ESP32 -> TX A7680C


// Su dung UART1 cho module GPS
HardwareSerial gpsSerial(1);
const int RXPin = 16; // Chan RX ESP32 nhan du lieu tu GPS
const int TXPin = 17; // Chan TX ESP32 gui du lieu den GPS

String senderNumber = ""; // Luu so dien thoai gui SMS den thiet bi

// Ten va mat khau WiFi (se duoc gui qua SMS)
String wifi_ssid = "";
String wifi_password = "";
bool wifi_credentials_set = false; // Co danh dau da nhan thong tin WiFi hay chua


// Thong tin server MQTT (HiveMQ Cloud)
const char* mqtt_server = "e40504b21fae4aac951e4629983f2823.s1.eu.hivemq.cloud";
const int mqtt_port = 8883;
const char* mqtt_username = "rainychameleon5";
const char* mqtt_password = "Khongnho5@";

// Topic MQTT
String mqtt_topic = "";


const int MQ2_PIN = 34;     // Chan analog doc cam bien khi MQ2

// Khoi tao cam bien MLX90614
Adafruit_MLX90614 mlx;
#define SDA_PIN 21          // Chan SDA cho I2C
#define SCL_PIN 22          // Chan SCL cho I2C

#define BUZZER_PIN 12       // Chan dieu khien coi bao dong


// Du lieu GPS raw (chi tiet tu ban tin NMEA)
struct GPSRawData {
  double latitude;
  char latitudeDir;
  double longitude;
  char longitudeDir;
  int satellites;
  double altitude;
  int hours, minutes, seconds;
  int day, month, year;
  String timestamp;
};

// Du lieu GPS sau khi xu ly
struct GPSData {
  double latitude;
  double longitude;
  String timestamp;
};


const unsigned long uploadInterval = 5000;  // Gui du lieu moi 5 giay
unsigned long lastUploadTime = 0;           // Thoi diem gui lan cuoi


bool gpsDataValid = false;       // Danh dau du lieu GPS hop le
GPSData latestGPSData;           // Du lieu GPS moi nhat
GPSRawData latestGPSRawData;     // Du lieu GPS raw moi nhat


WiFiClientSecure espClient;      // Client WiFi bao mat
PubSubClient client(espClient);  // MQTT client


bool alertMode = false;            // Bat/tat che do canh bao
String alertPhoneNumber = "";      // So dien thoai nhan canh bao
unsigned long lastAlertTime = 0;   // Thoi diem gui canh bao gan nhat
const unsigned long alertInterval = 2000; // Khoang thoi gian giua cac canh bao (2s)

float tempThresholdAmbient = 0; // Nguong nhiet do moi truong
float tempThresholdObject = 0;  // Nguong nhiet do doi tuong
int coThreshold = 0;            // Nguong nong do CO

String uartBuffer = ""; // Buffer luu du lieu doc tu SIM

// ================= Prototype cac ham =================

void setup_wifi();                                              // Ket noi WiFi
void reconnect();                                               // Ket noi lai MQTT
void callback(char* topic, byte* payload, unsigned int length); // Xu ly MQTT message
void publishAllData();                                          // Gui du lieu len MQTT
void processGPSData(String raw);                                // Xu ly chuoi GPS raw
void parseGPGGA(String gpgga);                                  // Phan tich ban tin GPGGA
void parseGPRMC(String gprmc);                                  // Phan tich ban tin GPRMC
void convertAndPrintLocalDateTime();                            // Chuyen doi thoi gian
double nmeaToDecimal(String nmeaCoord);                         // Chuyen NMEA sang decimal
String generateGoogleMapsLink(double lat, double lng);          // Tao link Google Maps
void sendSMS(String number, String message);                    // Gui SMS
void processIncomingSMS(String message);                        // Xu ly noi dung SMS
void checkIncomingSMS();                                        // Kiem tra SMS den

// ================= Ham setup =================

void setup() {
  Serial.begin(115200);                                   // UART debug
  gpsSerial.begin(9600, SERIAL_8N1, RXPin, TXPin);        // Khoi tao UART GPS
  A7680C.begin(115200, SERIAL_8N1, A7680C_RX, A7680C_TX); // Khoi tao UART SIM
  
  pinMode(BUZZER_PIN, OUTPUT);    // Cau hinh chan coi
  digitalWrite(BUZZER_PIN, LOW);  // Tat coi ban dau
  
  // -------- Cau hinh module SIM A7680C --------
  Serial.println("Dang cau hinh module SIM...");
  delay(1000);
  
  A7680C.println("AT");           // Kiem tra ket noi
  delay(1000);
  String response = A7680C.readString();
  Serial.println("Response AT: " + response);
  
  A7680C.println("AT+CMGF=1");    // Dat che do SMS text
  delay(1000);
  response = A7680C.readString();
  Serial.println("Response AT+CMGF: " + response);
  
  A7680C.println("AT+CSCS=\"GSM\""); // Dat bang ma GSM
  delay(1000);
  response = A7680C.readString();
  Serial.println("Response AT+CSCS: " + response);
  
  A7680C.println("AT+CNMI=2,2,0,0,0"); // Hien SMS ngay khi nhan
  delay(1000);
  response = A7680C.readString();
  Serial.println("Response AT+CNMI: " + response);
  
  A7680C.println("AT+CSQ");       // Kiem tra cuong do song
  delay(1000);
  response = A7680C.readString();
  Serial.println("Response AT+CSQ: " + response);
  
  A7680C.println("AT+CREG?");     // Kiem tra dang ky mang
  delay(1000);
  response = A7680C.readString();
  Serial.println("Response AT+CREG: " + response);

  Wire.begin(SDA_PIN, SCL_PIN);   // Khoi tao I2C

  // Khoi tao cam bien MLX90614
  if (!mlx.begin()) 
  {
    Serial.println("Khong tim thay cam bien MLX90614!");
  }
  else 
  {
    Serial.println("MLX90614 OK");
  }
  
  pinMode(MQ2_PIN, INPUT);        // Cau hinh chan MQ2
  analogReadResolution(12);       // Dat do phan giai ADC 12-bit

  // Chua ket noi WiFi, cho nhan thong tin qua SMS
  espClient.setInsecure();                  // Bo qua kiem tra chung chi SSL
  client.setServer(mqtt_server, mqtt_port); // Cau hinh MQTT server
  client.setCallback(callback);             // Dang ky ham callback
}

// ================= Ham loop =================

void loop() {
  // Ket noi MQTT neu da co WiFi
  if (wifi_credentials_set && !client.connected()) {
    reconnect();
  }
  client.loop(); // Xu ly MQTT

  // Doc gia tri cam bien
  float ambientTemp = mlx.readAmbientTempC(); // Nhiet do moi truong
  float objectTemp = mlx.readObjectTempC();   // Nhiet do doi tuong
  int mq2_value = analogRead(MQ2_PIN);        // Doc gia tri MQ2
  int co1 = (mq2_value * 1000) / 4096; // Quy doi gia tri CO

  // Xu ly buzzer
  if ((tempThresholdAmbient > 0 && ambientTemp > tempThresholdAmbient) || 
      (tempThresholdObject > 0 && objectTemp > tempThresholdObject) || 
      (coThreshold > 0 && co1 > coThreshold)) {
    digitalWrite(BUZZER_PIN, HIGH); // Bat coi
  } else {
    digitalWrite(BUZZER_PIN, LOW);  // Tat coi
  }

  // Xu ly du lieu tu module SIM
  checkIncomingSMS(); // Kiem tra SMS moi

  // Gui canh bao SMS neu den thoi gian
  if (alertMode && millis() - lastAlertTime >= alertInterval) {
    if (tempThresholdAmbient > 0 && ambientTemp > tempThresholdAmbient) {
      String alertMessage = "CANH BAO! Nhiet do moi truong dang o muc cao: " + String(ambientTemp, 1) + " do C (Nguong: " + String(tempThresholdAmbient) + " do C)";
      sendSMS(alertPhoneNumber, alertMessage);
      lastAlertTime = millis();
    }
    if (tempThresholdObject > 0 && objectTemp > tempThresholdObject) {
      String alertMessage = "CANH BAO! Nhiet do doi tuong dang o muc cao: " + String(objectTemp, 1) + " do C (Nguong: " + String(tempThresholdObject) + " do C)";
      sendSMS(alertPhoneNumber, alertMessage);
      lastAlertTime = millis();
    }
    if (coThreshold > 0 && co1 > coThreshold) {
      String alertMessage = "CANH BAO! Nong do CO dang o muc cao: " + String(co1) + " ppm (Nguong: " + String(coThreshold) + " ppm)";
      sendSMS(alertPhoneNumber, alertMessage);
      lastAlertTime = millis();
    }
  }

 // Doc va xu ly du lieu GPS
  static String gpsData = ""; // Buffer luu du lieu GPS
 
  while (gpsSerial.available()) // Khi co du lieu GPS trong bo dem
  {
    char c = gpsSerial.read();
    gpsData += c;
    if (c == '\n') {
      processGPSData(gpsData); // Xu ly mot dong NMEA
      gpsData = "";
    }
  }

  // Gui du lieu dinh ky
  if (wifi_credentials_set && millis() - lastUploadTime >= uploadInterval) {
    lastUploadTime = millis();
    if (gpsDataValid) {
      if (WiFi.status() == WL_CONNECTED) {
        publishAllData();  // Gui tat ca du lieu 
      }
    }
  }
}

/************************************************************
 * Cac ham xu ly cho module GPS
 * nmeaToDecimal: Chuyen toa do NMEA sang thap phan
 * convertAndPrintLocalDateTime: Chuyen sang gio Viet Nam
 * parseGPRMC: Phan tich ban tin GPRMC (time)
 * parseGPGGA: Phan tich ban tin GPGGA (date, location)
 * processGPSData: Xy ly chuoi GPS raw
 ************************************************************/

// ================= Chuyen toa do NMEA sang dang thap phan =================
double nmeaToDecimal(String nmeaCoord) {
  // Neu chuoi rong thi tra ve 0
  if (nmeaCoord == "") 
    return 0.0;

  // Gia tri raw dang ddmm.mmmm
  double raw = nmeaCoord.toDouble();
  int degrees = int(raw / 100);         // Lay phan do
  double minutes = raw - (degrees * 100); // Lay phan phut

  // Cong thuc chuyen sang do thap phan
  return degrees + (minutes / 60.0);
}

// ================= Chuyen thoi gian GPS sang gio Viet Nam =================
void convertAndPrintLocalDateTime() {
  int offsetHours = 7;   // Mui gio Viet Nam (UTC+7)
  latestGPSRawData.hours += offsetHours;

  // Neu qua 24h thi tang ngay
  if (latestGPSRawData.hours >= 24) 
  {
    latestGPSRawData.hours -= 24;
    latestGPSRawData.day++;
  }

  // Tao chuoi thoi gian dang YYYY-MM-DD HH:MM:SS
  char timeBuffer[20];
  snprintf(timeBuffer, sizeof(timeBuffer), "%04d-%02d-%02d %02d:%02d:%02d",
           latestGPSRawData.year, latestGPSRawData.month, latestGPSRawData.day,
           latestGPSRawData.hours, latestGPSRawData.minutes, latestGPSRawData.seconds);

  // Cap nhat timestamp cho GPS raw va GPS da xu ly
  latestGPSRawData.timestamp = String(timeBuffer);
  latestGPSData.timestamp = String(timeBuffer);
}

// ================= Phan tich ban tin GPRMC (ngay thang) =================
void parseGPRMC(String gprmc) {
  String tokens[15];     // Mang luu cac truong du lieu
  int tokenIndex = 0;
  int startIndex = 0;

  // Tach chuoi theo dau , va *
  for (int i = 0; i < gprmc.length(); i++) {
    if (gprmc[i] == ',' || gprmc[i] == '*') {
      tokens[tokenIndex++] = gprmc.substring(startIndex, i);
      startIndex = i + 1;
    }
  }

  // Lay thong tin ngay thang nam o index thu 10
  if (tokenIndex > 9) {
    String utcDate = tokens[9];   // Dinh dang ddmmyy
    latestGPSRawData.day = utcDate.substring(0, 2).toInt();
    latestGPSRawData.month = utcDate.substring(2, 4).toInt();
    latestGPSRawData.year = 2000 + utcDate.substring(4, 6).toInt();
  }
}

// ================= Phan tich ban tin GPGGA (thoi gian, toa do, so ve tinh) =================
void parseGPGGA(String gpgga) {
  String tokens[15];
  int tokenIndex = 0;
  int startIndex = 0;

  // Tach cac truong du lieu
  for (int i = 0; i < gpgga.length(); i++) {
    if (gpgga[i] == ',' || gpgga[i] == '*') {
      tokens[tokenIndex++] = gpgga.substring(startIndex, i);
      startIndex = i + 1;
    }
  }

  if (tokenIndex > 1) {
    // Lay thoi gian UTC
    String utcTime = tokens[1];
    latestGPSRawData.hours = utcTime.substring(0, 2).toInt();
    latestGPSRawData.minutes = utcTime.substring(2, 4).toInt();
    latestGPSRawData.seconds = utcTime.substring(4, 6).toInt();

    // Lay toa do va huong cua kinh do
    latestGPSRawData.latitude = nmeaToDecimal(tokens[2]);
    latestGPSData.latitude = nmeaToDecimal(tokens[2]);
    latestGPSRawData.latitudeDir = tokens[3].charAt(0);

    // Lay toa do va huong cua vi do
    latestGPSRawData.longitude = nmeaToDecimal(tokens[4]);
    latestGPSData.longitude = nmeaToDecimal(tokens[4]);
    latestGPSRawData.longitudeDir = tokens[5].charAt(0);

    // Lay so ve tinh va do cao
    latestGPSRawData.satellites = tokens[7].toInt();
    latestGPSRawData.altitude = tokens[9].toDouble();

    // Kiem tra tinh hop le cua GPS
    if (latestGPSRawData.satellites >= 4) {
      if (latestGPSData.latitude != 0 || latestGPSData.longitude != 0) {
        gpsDataValid = true;
      } else {
        gpsDataValid = false;
      }
    } else {
      gpsDataValid = false;
    }
  }
}

// ================= Xu ly chuoi GPS raw =================
void processGPSData(String raw) {
  if (raw.startsWith("$GPGGA")) {
    parseGPGGA(raw);               // Xu ly du lieu vi tri
    convertAndPrintLocalDateTime();// Chuyen thoi gian sang gio VN
  } else if (raw.startsWith("$GPRMC")) {
    parseGPRMC(raw);               // Xu ly ngay thang nam
  }
}

/************************************************************
 * Cac ham xu ly cho module sim A7680C
 * sendSMS: ham gui SMS
 * checkIncomingSMS: kiem tra SMS duoc gui den
 * processIncomingSMS: xu ly noi dung SMS
 ************************************************************/

// ================= Gui SMS =================
void sendSMS(String number, String message) {
  Serial.println("Dang gui SMS den: " + number);
  Serial.println("Noi dung: " + message);

  A7680C.println("AT+CMGF=1"); // Che do SMS text
  delay(100);
  String response = A7680C.readString();
  Serial.println("Response AT+CMGF: " + response);

  A7680C.println("AT+CSCS=\"GSM\""); // Bang ma GSM
  delay(100);
  response = A7680C.readString();
  Serial.println("Response AT+CSCS: " + response);

  A7680C.println("AT+CMGS=\"" + number + "\""); // Gui SMS toi so
  delay(100);
  response = A7680C.readString();
  Serial.println("Response AT+CMGS: " + response);

  A7680C.print(message); // Gui noi dung
  delay(100);
  A7680C.write(26);      // Ctrl+Z ket thuc SMS
  delay(500);

  response = A7680C.readString();
  Serial.println("Response sau khi gui: " + response);
}

// ================= Kiem tra SMS den =================
void checkIncomingSMS() {
  if (A7680C.available()) {
    String response = A7680C.readString();
    Serial.println("Nhan tu SIM: " + response);

    // Neu la tin nhan moi
    if (response.indexOf("+CMT:") != -1) {
      Serial.println("Phat hien tin nhan moi");

      // Tach so dien thoai nguoi gui
      int phoneStartIndex = response.indexOf("\"+") + 2;
      int phoneEndIndex = response.indexOf("\",", phoneStartIndex);

      if (phoneStartIndex > 1 && phoneEndIndex > phoneStartIndex) {
        senderNumber = response.substring(phoneStartIndex, phoneEndIndex);
        Serial.println("So nguoi gui: " + senderNumber);

        // Lay noi dung tin nhan
        int contentStartIndex = response.indexOf("\n", phoneEndIndex) + 1;
        if (contentStartIndex > 0) {
          String message = response.substring(contentStartIndex);
          message.trim();
          Serial.println("Noi dung SMS: " + message);

          // Xu ly noi dung SMS
          processIncomingSMS(message);
        }
      }
    }
  }
}

// ================= Xu ly noi dung SMS nhan duoc =================
void processIncomingSMS(String message) {
  // Luu ban goc cua tin nhan (giu nguyen hoa thuong)
  String originalMessage = message;

  // Tao ban sao de kiem tra tu khoa (chuyen ve chu thuong)
  String checkMessage = message;
  checkMessage.toLowerCase();

  // Debug: in ra tin nhan dang xu ly
  Serial.println("Dang xu ly tin nhan: " + originalMessage);
  
  /* ===================== CAU HINH WIFI ===================== */
  if (checkMessage.indexOf("wifi:") != -1) {

    // Tim vi tri "wifi:" trong tin nhan goc voi nhieu kieu viet
    int startIndex = originalMessage.indexOf("WIFI:");
    if (startIndex == -1) {
      startIndex = originalMessage.indexOf("wifi:");
    }
    if (startIndex == -1) {
      startIndex = originalMessage.indexOf("WiFi:");
    }
    if (startIndex == -1) {
      startIndex = originalMessage.indexOf("Wifi:");
    }
    
    if (startIndex != -1) {
      // Lay chuoi thong tin WiFi sau "wifi:"
      String wifiInfo = originalMessage.substring(startIndex + 5);
      wifiInfo.trim(); // loai bo dau cach thua

      // Tim dau phay tach SSID va password
      int commaIndex = wifiInfo.indexOf(",");
      if (commaIndex != -1) {

        // Lay SSID va password
        wifi_ssid = wifiInfo.substring(0, commaIndex);
        wifi_password = wifiInfo.substring(commaIndex + 1);
        wifi_credentials_set = true; // da nhan duoc thong tin wifi

        // Gui tin nhan phan hoi xac nhan
        String response = "Da cap nhat thong tin WiFi:\nSSID: " + wifi_ssid + "\nPassword: " + wifi_password;
        sendSMS(senderNumber, response);

        // Ngat ket noi WiFi hien tai neu dang ket noi
        if (WiFi.status() == WL_CONNECTED) 
        {
          WiFi.disconnect();
        }

        // Ket noi lai WiFi voi thong tin moi
        setup_wifi();
      }
      else 
      {
        // Tin nhan sai dinh dang
        String errorMsg = "Dinh dang tin nhan khong hop le. Vui long nhap theo dinh dang: wifi: ssid,password";
        sendSMS(senderNumber, errorMsg);
      }
    }
  }

  /* ===================== DOI TEN MQTT TOPIC ===================== */
  else if (checkMessage.indexOf("name:") != -1) {

    // Tach ten topic moi tu tin nhan
    int nameStart = message.indexOf("name:") + 5;
    String newTopic = message.substring(nameStart);
    newTopic.trim(); // bo dau cach

    // Debug: in ra topic cu va moi
    Serial.println("Ten topic hien tai: " + mqtt_topic);
    Serial.println("Ten topic moi: " + newTopic);
    
    if (newTopic.length() > 0) {
      String oldTopic = mqtt_topic;

      // Huy dang ky topic cu neu MQTT dang ket noi
      if (client.connected() && oldTopic.length() > 0) {
        Serial.println("Dang huy dang ky topic cu: " + oldTopic);
        client.unsubscribe(oldTopic.c_str()); // huy dang ky topic cu
        delay(500);
      }

      // Cap nhat topic moi
      mqtt_topic = newTopic;
      Serial.println("Da cap nhat topic moi: " + mqtt_topic);

      // Dang ky topic moi neu MQTT dang ket noi
      if (client.connected()) {
        Serial.println("Dang dang ky topic moi: " + mqtt_topic);
        client.subscribe(mqtt_topic.c_str()); // dang ky topic moi
        delay(500);
      }

      // Gui tin nhan xac nhan
      String response;
      if (oldTopic.length() > 0) {
        response = "Da doi ten topic tu " + oldTopic + " thanh: " + mqtt_topic;
      } else {
        response = "Da dang ky ten topic thanh: " + mqtt_topic;
      }
      sendSMS(senderNumber, response);
    } else {
      // Topic khong hop le
      String errorMsg = "Ten topic khong hop le. Vui long nhap lai theo dinh dang: name: <ten topic>";
      sendSMS(senderNumber, errorMsg);
    }
  }

  /* ===================== DOC NHIET DO ===================== */
  else if (checkMessage.indexOf("temp") != -1) {

    // Doc nhiet do moi truong va doi tuong tu cam bien MLX
    float ambientTemp = mlx.readAmbientTempC();
    float objectTemp = mlx.readObjectTempC();

    // Tao noi dung tin nhan
    String tempMessage = "Nhiet do moi truong: " + String(int(ambientTemp)) + " do C\n";
    tempMessage += "Nhiet do doi tuong: " + String(int(objectTemp)) + " do C";

    // Gui SMS
    sendSMS(senderNumber, tempMessage);
  }

  /* ===================== LAY VI TRI GPS ===================== */
  else if (checkMessage.indexOf("loc") != -1) {

    if (gpsDataValid) {
      // Tao noi dung vi tri
      String locationMessage = "Vi tri hien tai:\n";
      locationMessage += "Vi do: " + String(latestGPSData.latitude, 6) + "\n";
      locationMessage += "Kinh do: " + String(latestGPSData.longitude, 6) + "\n";
      locationMessage += "Link: " + generateGoogleMapsLink(latestGPSData.latitude, latestGPSData.longitude);

      sendSMS(senderNumber, locationMessage);
    } else {
      // GPS chua hop le
      String errorMessage = "Khong the lay vi tri GPS. Vui long thu lai sau.";
      sendSMS(senderNumber, errorMessage);
    }
  }

  /* ===================== DOC CAM BIEN GAS MQ2 ===================== */
  else if (checkMessage.indexOf("mq") != -1) {

    // Doc gia tri analog tu MQ2
    int mq2_value = analogRead(MQ2_PIN);

    // Quy doi gia tri sang ppm (uoc luong)
    int co1 = (mq2_value *1000) / 4096;

    // Tao noi dung tin nhan
    String gasMessage = "Thong so khi gas:\n";
    gasMessage += "Gia tri analog: " + String(mq2_value) + "\n";
    gasMessage += "Nong do CO: " + String(co1) + " ppm";

    sendSMS(senderNumber, gasMessage);
  }

  /* ===================== DANG KY CANH BAO ===================== */
  else if (checkMessage.indexOf("dangki") != -1) {

    // Bat che do canh bao
    alertMode = true;
    alertPhoneNumber = senderNumber;

    String alertMessage = "Da kich hoat che do canh bao. Se gui canh bao khi nhiet do hoac nong do CO vuot qua nguong.";
    sendSMS(senderNumber, alertMessage);
  }

  /* ===================== HUY CANH BAO ===================== */
  else if (checkMessage.indexOf("huy") != -1) {

    // Tat che do canh bao
    alertMode = false;
    alertPhoneNumber = "";
    lastAlertTime = 0;

    String endMessage = "Da tat che do canh bao. Tat ca canh bao da duoc dung lai.";
    sendSMS(senderNumber, endMessage);
  }

  /* ===================== LENH KHONG HOP LE ===================== */
  else {
    Serial.println("Tin nhan khong hop le");
  }
}


/************************************************************
 * Cac ham xu ly cho ket noi wifi và MQTT
 * setup_wifi: ket noi wifi
 * reconnect: ket noi lai MQTT
 * callback: xu ly du lieu MQTT nhan duoc
 * publishAllData: gui du lieu len MQTT
 ************************************************************/

// ================= Ket noi WiFi =================
void setup_wifi() {
  delay(10);
  Serial.print("Connecting to ");
  Serial.println(wifi_ssid);

  // Bat dau ket noi WiFi
  WiFi.begin(wifi_ssid.c_str(), wifi_password.c_str());

  // Cho den khi ket noi thanh cong
  while (WiFi.status() != WL_CONNECTED) {
    Serial.print(".");
    delay(500);
  }

  Serial.println("\nWiFi connected!");
  Serial.println("IP address: ");
  Serial.println(WiFi.localIP());
}

// ================= Ket noi lai MQTT =================
void reconnect() {
  while (!client.connected()) {
    Serial.print("Attempting MQTT connection...");
    String clientID = "ESP32Sensors-";
    clientID += String(random(0xffff), HEX);

    // Neu WiFi mat ket noi thi ket noi lai
    if (WiFi.status() != WL_CONNECTED) {
      Serial.println("WiFi disconnected! Reconnecting...");
      setup_wifi();
      delay(5000);
      continue;
    }

    // Thu ket noi MQTT
    if (client.connect(clientID.c_str(), mqtt_username, mqtt_password)) {
      Serial.println("MQTT connected");

      // Dang ky topic neu da co
      if (mqtt_topic.length() > 0) {
        client.subscribe(mqtt_topic.c_str());
        Serial.println("Subscribed to topic: " + mqtt_topic);
      } else {
        Serial.println("Chua co ten topic. Gui SMS de dang ky topic");
      }
    } else {
      Serial.print("MQTT connection failed, rc=");
      Serial.print(client.state());
      Serial.println(" try again in 5 seconds");
      delay(5000);
    }
  }
}

// ================= Xu ly du lieu MQTT nhan ve =================
void callback(char* topic, byte* payload, unsigned int length) {
  String message = "";

  // Chuyen payload thanh chuoi
  for (int i = 0; i < length; i++) {
    message += (char)payload[i];
  }

  Serial.println("Message arrived [" + String(topic) + "] " + message);

  // Kiem tra tin nhan co chua nguong canh bao
  if (message.indexOf("nguong_nhiet_do_moi_truong") != -1) {
    DynamicJsonDocument doc(1024);
    DeserializationError error = deserializeJson(doc, message);

    if (!error) {
      // Cap nhat nguong nhiet do moi truong
      if (doc.containsKey("nguong_nhiet_do_moi_truong")) {
        tempThresholdAmbient = doc["nguong_nhiet_do_moi_truong"];
        Serial.println("Cap nhat nguong nhiet do moi truong: " + String(tempThresholdAmbient));
      }

      // Cap nhat nguong nhiet do doi tuong
      if (doc.containsKey("nguong_nhiet_do_doi_tuong")) {
        tempThresholdObject = doc["nguong_nhiet_do_doi_tuong"];
        Serial.println("Cap nhat nguong nhiet do doi tuong: " + String(tempThresholdObject));
      }

      // Cap nhat nguong CO
      if (doc.containsKey("nguong_nong_do_co")) {
        coThreshold = doc["nguong_nong_do_co"];
        Serial.println("Cap nhat nguong nong do CO: " + String(coThreshold));
      }
    }
  }
}

// ================= Tao link Google Maps =================
String generateGoogleMapsLink(double lat, double lng) {
  return "https://www.google.com/maps/place/" + String(lat, 6) + "," + String(lng, 6);
}

// ================= Gui tat ca du lieu len MQTT =================
void publishAllData() {
  if (gpsDataValid) {

    // Doc cam bien
    int mq2_value = analogRead(MQ2_PIN);
    int co1 = (mq2_value *1000) / 4096;
    float ambientTemp = mlx.readAmbientTempC();
    float objectTemp = mlx.readObjectTempC();

    Serial.println("Preparing to publish data...");
    Serial.println("GPS - Lat: " + String(latestGPSData.latitude) + ", Lon: " + String(latestGPSData.longitude));
    Serial.println("Sensor - CO: " + String(co1) + ", Temp: " + String(objectTemp));

    DynamicJsonDocument doc(1024);

    // Tao link Google Maps
    String googleMapsLink = generateGoogleMapsLink(latestGPSData.latitude, latestGPSData.longitude);

    // Dua du lieu GPS vao JSON
    doc["latitude"] = latestGPSData.latitude;
    doc["longitude"] = latestGPSData.longitude;
    doc["google_maps_link"] = googleMapsLink;
    doc["timestamp"] = latestGPSData.timestamp;

    // Dua du lieu cam bien vao JSON
    doc["co_level"] = co1;
    doc["analog"] = mq2_value;
    doc["ambient_temp"] = ambientTemp;
    doc["object_temp"] = objectTemp;

    // In ra du lieu truoc khi gui
    Serial.println("Data to be published:");
    serializeJsonPretty(doc, Serial);
    Serial.println();

    char mqtt_message[1024];
    serializeJson(doc, mqtt_message);

    Serial.println("Publishing to topic: " + mqtt_topic);
    Serial.println("Message: " + String(mqtt_message));

    // Gui du lieu len MQTT
    if (client.publish(mqtt_topic.c_str(), mqtt_message)) {
      Serial.println("Data published successfully");
    } 
    else 
    {
      Serial.println("Failed to publish data");
    }
  } 
  else 
  {
    Serial.println("GPS data not valid, skipping publish");
  }
}