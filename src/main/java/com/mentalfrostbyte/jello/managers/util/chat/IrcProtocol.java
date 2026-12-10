package com.mentalfrostbyte.jello.managers.util.chat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Small, bounded IRC wire codec. No game or rendering dependencies. */
final class IrcProtocol {
    static final int MAX_LINE_BYTES = 512;

    record Line(String prefix, String command, List<String> parameters) {
        String parameter(int index) { return index < parameters.size() ? parameters.get(index) : ""; }
        String nick() {
            int bang = prefix.indexOf('!');
            return bang < 0 ? prefix : prefix.substring(0, bang);
        }
    }

    private IrcProtocol() { }

    static Line parse(String raw) throws IOException {
        validateWireLine(raw);
        int cursor = 0;
        if (raw.startsWith("@")) {
            cursor = raw.indexOf(' ');
            if (cursor < 0) throw new IOException("IRC tags have no command");
            cursor++;
        }
        while (cursor < raw.length() && raw.charAt(cursor) == ' ') cursor++;
        String prefix = "";
        if (cursor < raw.length() && raw.charAt(cursor) == ':') {
            int end = raw.indexOf(' ', cursor);
            if (end < 0) throw new IOException("IRC prefix has no command");
            prefix = raw.substring(cursor + 1, end);
            cursor = end + 1;
        }
        while (cursor < raw.length() && raw.charAt(cursor) == ' ') cursor++;
        int end = raw.indexOf(' ', cursor);
        if (end < 0) end = raw.length();
        String command = raw.substring(cursor, end).toUpperCase(Locale.ROOT);
        if (!command.matches("[A-Z]+|[0-9]{3}")) throw new IOException("Invalid IRC command");
        cursor = end;
        ArrayList<String> parameters = new ArrayList<>();
        while (cursor < raw.length()) {
            while (cursor < raw.length() && raw.charAt(cursor) == ' ') cursor++;
            if (cursor == raw.length()) break;
            if (parameters.size() == 15) throw new IOException("Too many IRC parameters");
            if (raw.charAt(cursor) == ':') {
                parameters.add(raw.substring(cursor + 1));
                break;
            }
            end = raw.indexOf(' ', cursor);
            if (end < 0) end = raw.length();
            parameters.add(raw.substring(cursor, end));
            cursor = end;
        }
        return new Line(prefix, command, List.copyOf(parameters));
    }

    static void validateWireLine(String line) throws IOException {
        if (line == null || line.indexOf('\r') >= 0 || line.indexOf('\n') >= 0 || line.indexOf('\0') >= 0
                || !validUnicode(line) || line.getBytes(StandardCharsets.UTF_8).length > MAX_LINE_BYTES - 2) {
            throw new IOException("IRC line must fit 512 UTF-8 bytes including CRLF");
        }
    }

    static String readLine(InputStream input) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(128);
        int value;
        while ((value = input.read()) != -1) {
            if (bytes.size() >= MAX_LINE_BYTES) throw new IOException("IRC server line exceeds 512 bytes");
            bytes.write(value);
            if (value == '\n') {
                byte[] raw = bytes.toByteArray();
                if (raw.length < 2 || raw[raw.length - 2] != '\r') throw new IOException("IRC line must end with CRLF");
                String line = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT)
                        .decode(ByteBuffer.wrap(raw, 0, raw.length - 2)).toString();
                validateWireLine(line);
                return line;
            }
        }
        if (bytes.size() != 0) throw new IOException("IRC connection ended during a line");
        return null;
    }

    static String fold(String value) {
        if (value == null) return "";
        StringBuilder result = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            result.append(switch (c) {
                case '[' -> '{'; case ']' -> '}'; case '\\' -> '|'; case '^' -> '~';
                default -> c >= 'A' && c <= 'Z' ? (char) (c + 32) : c;
            });
        }
        return result.toString();
    }

    static boolean validNickname(String value) {
        if (value == null || value.isEmpty() || value.length() > 32) return false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            boolean letter = c >= 'A' && c <= 'Z' || c >= 'a' && c <= 'z';
            boolean special = "[]\\`_^{}|".indexOf(c) >= 0;
            if (!letter && !special && !(i > 0 && (c == '-' || c >= '0' && c <= '9'))) return false;
        }
        return true;
    }

    static boolean validUnicode(String text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isHighSurrogate(c)) {
                if (++i >= text.length() || !Character.isLowSurrogate(text.charAt(i))) return false;
            } else if (Character.isLowSurrogate(c)) return false;
        }
        return true;
    }
}
