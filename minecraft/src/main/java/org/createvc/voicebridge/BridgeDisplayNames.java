package org.createvc.voicebridge;

import java.util.UUID;

/** Discord voice channels allow spaces; keep the SVC name rather than a UUID label. */
public final class BridgeDisplayNames {
    static String channelName(String groupName, UUID groupId) {
        StringBuilder clean = new StringBuilder();
        if (groupName != null) groupName.codePoints()
                .filter(c -> !Character.isISOControl(c) && Character.getType(c) != Character.FORMAT)
                .forEach(clean::appendCodePoint);
        String name = clean.toString().strip();
        if (name.isEmpty()) return "SVC group " + groupId.toString().substring(0, 8);
        int end = Math.min(name.length(), 100);
        if (end < name.length() && Character.isHighSurrogate(name.charAt(end - 1))) end--;
        return name.substring(0, end).strip();
    }

    private BridgeDisplayNames() {}
}
