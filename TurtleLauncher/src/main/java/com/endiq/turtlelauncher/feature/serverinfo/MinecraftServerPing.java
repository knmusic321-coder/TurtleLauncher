package com.endiq.turtlelauncher.feature.serverinfo;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/**
 * Minecraft Server List Ping (1.7 and newer): handshake + status request, then the server's
 * JSON status. Standard sockets only - no library, no permission beyond INTERNET.
 */
public final class MinecraftServerPing {

    /** One answer. {@link #error} is null when the server replied. */
    public static final class Status {
        public String motd = "";
        public String version = "";
        public int protocol = -1;
        public int online = -1;
        public int max = -1;
        public long latencyMs = -1;
        public String sample = "";
        public String modType = "";
        public boolean secureChat = false;
        public String error;
    }

    /** 1.8; every server answers status with its own version anyway. */
    private static final int PROTOCOL = 47;
    private static final Pattern FORMATTING = Pattern.compile("(?i)\u00a7[0-9a-fk-or]");
    private static final int MAX_PACKET = 8 * 1024 * 1024;

    private MinecraftServerPing() {}

    public static Status ping(String input, int timeoutMs) {
        Status status = new Status();
        String[] hostPort = splitAddress(input);
        if (hostPort == null) {
            status.error = "bad address";
            return status;
        }
        Socket socket = new Socket();
        try {
            socket.connect(new InetSocketAddress(hostPort[0], Integer.parseInt(hostPort[1])), timeoutMs);
            socket.setSoTimeout(timeoutMs);
            DataOutputStream out = new DataOutputStream(socket.getOutputStream());

            ByteArrayOutputStream handshakeBytes = new ByteArrayOutputStream();
            DataOutputStream handshake = new DataOutputStream(handshakeBytes);
            writeVarInt(handshake, 0x00);
            writeVarInt(handshake, PROTOCOL);
            writeString(handshake, hostPort[0]);
            handshake.writeShort(Integer.parseInt(hostPort[1]));
            writeVarInt(handshake, 1);
            writeVarInt(out, handshakeBytes.size());
            handshakeBytes.writeTo(out);
            writeVarInt(out, 1);
            writeVarInt(out, 0x00);
            out.flush();

            long start = System.nanoTime();
            DataInputStream in = new DataInputStream(socket.getInputStream());
            int length = readVarInt(in);
            if (length <= 0 || length > MAX_PACKET) throw new IOException("bad packet length " + length);
            if (readVarInt(in) != 0x00) throw new IOException("unexpected packet");
            int jsonLength = readVarInt(in);
            if (jsonLength <= 0 || jsonLength > length) throw new IOException("bad json length " + jsonLength);
            byte[] json = new byte[jsonLength];
            in.readFully(json);
            status.latencyMs = (System.nanoTime() - start) / 1_000_000L;
            parse(status, new JSONObject(new String(json, StandardCharsets.UTF_8)));
        } catch (Exception e) {
            String message = e.getMessage();
            status.error = (message == null || message.isEmpty()) ? e.getClass().getSimpleName() : message;
        } finally {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
        return status;
    }

    /** "host:port", "[::1]:25565" or a bare host (port 25565). Null when it cannot be read. */
    private static String[] splitAddress(String input) {
        if (input == null) return null;
        String address = input.trim();
        if (address.startsWith("minecraft://")) address = address.substring("minecraft://".length());
        address = address.replaceAll("/+$", "");
        if (address.isEmpty()) return null;
        String host;
        String port = "25565";
        if (address.startsWith("[")) {
            int end = address.indexOf(']');
            if (end < 0) return null;
            host = address.substring(1, end);
            if (address.length() > end + 2 && address.charAt(end + 1) == ':') {
                port = address.substring(end + 2);
            }
        } else if (address.indexOf(':') >= 0 && address.indexOf(':') == address.lastIndexOf(':')) {
            host = address.substring(0, address.indexOf(':'));
            port = address.substring(address.indexOf(':') + 1);
        } else {
            host = address;
        }
        try {
            Integer.parseInt(port);
        } catch (NumberFormatException e) {
            return null;
        }
        return host.isEmpty() ? null : new String[]{host, port};
    }

    private static void parse(Status status, JSONObject json) {
        JSONObject version = json.optJSONObject("version");
        if (version != null) {
            status.version = version.optString("name", "");
            status.protocol = version.optInt("protocol", -1);
        }
        JSONObject players = json.optJSONObject("players");
        if (players != null) {
            status.online = players.optInt("online", -1);
            status.max = players.optInt("max", -1);
            JSONArray sample = players.optJSONArray("sample");
            if (sample != null) {
                StringBuilder names = new StringBuilder();
                for (int i = 0; i < sample.length() && i < 6; i++) {
                    JSONObject entry = sample.optJSONObject(i);
                    if (entry == null) continue;
                    if (names.length() > 0) names.append(", ");
                    names.append(entry.optString("name", ""));
                }
                status.sample = names.toString();
            }
        }
        status.motd = clean(flatten(json.opt("description")));
        JSONObject modInfo = json.optJSONObject("modinfo");
        if (modInfo != null) status.modType = modInfo.optString("type", "");
        status.secureChat = json.optBoolean("enforcesSecureChat", false);
    }

    /** Description is a string, or an object with "text" and "extra" - flatten both. */
    private static String flatten(Object description) {
        if (description == null) return "";
        if (description instanceof String) return (String) description;
        if (description instanceof JSONArray) {
            StringBuilder text = new StringBuilder();
            JSONArray parts = (JSONArray) description;
            for (int i = 0; i < parts.length(); i++) text.append(flatten(parts.opt(i)));
            return text.toString();
        }
        if (description instanceof JSONObject) {
            JSONObject object = (JSONObject) description;
            StringBuilder text = new StringBuilder(object.optString("text", ""));
            text.append(flatten(object.opt("extra")));
            return text.toString();
        }
        return description.toString();
    }

    private static String clean(String text) {
        return FORMATTING.matcher(text).replaceAll("").replace('\n', ' ').trim();
    }

    private static void writeString(DataOutputStream out, String value) throws IOException {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        writeVarInt(out, bytes.length);
        out.write(bytes);
    }

    private static void writeVarInt(DataOutputStream out, int value) throws IOException {
        while (true) {
            if ((value & ~0x7F) == 0) {
                out.writeByte(value);
                return;
            }
            out.writeByte((value & 0x7F) | 0x80);
            value >>>= 7;
        }
    }

    private static int readVarInt(DataInputStream in) throws IOException {
        int value = 0;
        int shift = 0;
        while (true) {
            int current = in.readUnsignedByte();
            value |= (current & 0x7F) << shift;
            if ((current & 0x80) == 0) return value;
            shift += 7;
            if (shift > 35) throw new EOFException("VarInt too long");
        }
    }
}
