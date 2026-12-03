package se.habets.watchy;

import android.net.Uri;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import javax.net.ssl.HttpsURLConnection;

final class Weather {
    static byte[] fetch() {
        if (BuildConfig.WEATHER_KEY.isEmpty()) return null;
        HttpsURLConnection connection = null;
        try {
            String url = "https://api.openweathermap.org/data/2.5/weather?units=metric&id="
                + Uri.encode(BuildConfig.WEATHER_CITY) + "&appid=" + Uri.encode(BuildConfig.WEATHER_KEY);
            connection = (HttpsURLConnection) new URL(url).openConnection();
            connection.setConnectTimeout(2000);
            connection.setReadTimeout(2000);
            try (InputStream input = connection.getInputStream()) {
                ByteArrayOutputStream body = new ByteArrayOutputStream();
                byte[] chunk = new byte[512];
                int count;
                while ((count = input.read(chunk)) != -1) {
                    if (body.size() + count > 16384) return null;
                    body.write(chunk, 0, count);
                }
                JSONObject result = new JSONObject(new String(body.toByteArray(), StandardCharsets.UTF_8));
                long time = result.getLong("dt");
                long now = Instant.now().getEpochSecond();
                long temp = Math.round(result.getJSONObject("main").getDouble("temp"));
                int condition = result.getJSONArray("weather").getJSONObject(0).getInt("id");
                if (time < now - 7200 || time > now + 300 || temp < -128 || temp > 127 ||
                    condition < 200 || condition > 804) return null;
                return ByteBuffer.allocate(7).putInt((int)time).putShort((short)condition)
                    .put((byte)temp).array();
            }
        } catch (IOException | org.json.JSONException e) {
            return null;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private Weather() {}
}
