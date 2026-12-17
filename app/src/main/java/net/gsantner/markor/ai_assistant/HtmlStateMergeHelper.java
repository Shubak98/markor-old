package net.gsantner.markor.ai_assistant;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

public final class HtmlStateMergeHelper {
    private HtmlStateMergeHelper() {
    }

    static HtmlStateStorageHelper.State merge(final HtmlStateStorageHelper.State local,
            final HtmlStateStorageHelper.State remote) throws IOException {
        if (local == null || remote == null) {
            throw new IllegalArgumentException("Both HTML state versions are required.");
        }
        final Map<String, HtmlStateStorageHelper.Entry> mergedEntries =
                new java.util.LinkedHashMap<>();
        final TreeSet<String> keys = new TreeSet<>();
        keys.addAll(local.entries.keySet());
        keys.addAll(remote.entries.keySet());
        for (String key : keys) {
            if (HtmlStateStorageHelper.isIgnoredKey(key)) {
                continue;
            }
            final HtmlStateStorageHelper.Entry localEntry = local.entries.get(key);
            final HtmlStateStorageHelper.Entry remoteEntry = remote.entries.get(key);
            if (localEntry == null) {
                mergedEntries.put(key, remoteEntry);
            } else if (remoteEntry == null) {
                mergedEntries.put(key, localEntry);
            } else {
                mergedEntries.put(key, mergeEntry(localEntry, local.deviceId,
                        remoteEntry, remote.deviceId));
            }
        }
        return new HtmlStateStorageHelper.State(
                Math.max(local.updatedAt, remote.updatedAt), local.deviceId, mergedEntries);
    }

    static boolean hasSameData(final HtmlStateStorageHelper.State first,
            final HtmlStateStorageHelper.State second) {
        if (first == null || second == null || first.updatedAt != second.updatedAt
                || !first.entries.keySet().equals(second.entries.keySet())) {
            return false;
        }
        for (String key : first.entries.keySet()) {
            final HtmlStateStorageHelper.Entry firstEntry = first.entries.get(key);
            final HtmlStateStorageHelper.Entry secondEntry = second.entries.get(key);
            if (firstEntry.updatedAt != secondEntry.updatedAt
                    || firstEntry.deleted != secondEntry.deleted
                    || !firstEntry.value.equals(secondEntry.value)) {
                return false;
            }
        }
        return true;
    }

    static HtmlStateStorageHelper.State mergeJson(final String localJson,
            final String remoteJson, final String fallbackDeviceId) throws IOException {
        try {
            final HtmlStateStorageHelper.State local =
                    HtmlStateStorageHelper.parseState(localJson, fallbackDeviceId);
            final HtmlStateStorageHelper.State remote =
                    HtmlStateStorageHelper.parseState(remoteJson, fallbackDeviceId);
            return merge(local, remote);
        } catch (JSONException exception) {
            throw new IOException("Could not merge the HTML state sidecar.", exception);
        }
    }

    private static HtmlStateStorageHelper.Entry mergeEntry(
            final HtmlStateStorageHelper.Entry local, final String localDeviceId,
            final HtmlStateStorageHelper.Entry remote, final String remoteDeviceId)
            throws IOException {
        if (local.deleted != remote.deleted) {
            if (local.deleted && local.updatedAt > remote.updatedAt) {
                return local;
            }
            if (remote.deleted && remote.updatedAt > local.updatedAt) {
                return remote;
            }
            if (local.deleted) {
                return remote;
            }
            return local;
        }
        if (local.deleted) {
            return preferred(local, localDeviceId, remote, remoteDeviceId);
        }
        if (local.value.equals(remote.value)) {
            final HtmlStateStorageHelper.Entry winner =
                    preferred(local, localDeviceId, remote, remoteDeviceId);
            return new HtmlStateStorageHelper.Entry(winner.value,
                    Math.max(local.updatedAt, remote.updatedAt), false);
        }
        if (!same(localDeviceId, remoteDeviceId)) {
            final JSONObject localObject = parseObject(local.value);
            final JSONObject remoteObject = parseObject(remote.value);
            if (localObject != null && remoteObject != null) {
                final Object mergedObject = mergeJsonValue(localObject, remoteObject,
                        local.updatedAt, localDeviceId, remote.updatedAt, remoteDeviceId);
                return new HtmlStateStorageHelper.Entry(mergedObject.toString(),
                        Math.max(local.updatedAt, remote.updatedAt), false);
            }
        }
        return preferred(local, localDeviceId, remote, remoteDeviceId);
    }

    private static Object mergeJsonValue(final Object local, final Object remote,
            final long localUpdatedAt, final String localDeviceId,
            final long remoteUpdatedAt, final String remoteDeviceId) throws IOException {
        if (local instanceof JSONObject && remote instanceof JSONObject) {
            return mergeObjects((JSONObject) local, (JSONObject) remote,
                    localUpdatedAt, localDeviceId, remoteUpdatedAt, remoteDeviceId);
        }
        if (local instanceof JSONArray && remote instanceof JSONArray
                && hasOnlyStringOrNumberValues((JSONArray) local)
                && hasOnlyStringOrNumberValues((JSONArray) remote)) {
            return unionArrays((JSONArray) local, (JSONArray) remote);
        }
        return preferredValue(local, localUpdatedAt, localDeviceId,
                remote, remoteUpdatedAt, remoteDeviceId);
    }

    private static JSONObject mergeObjects(final JSONObject local, final JSONObject remote,
            final long localUpdatedAt, final String localDeviceId,
            final long remoteUpdatedAt, final String remoteDeviceId) throws IOException {
        final JSONObject merged = new JSONObject();
        final TreeSet<String> keys = new TreeSet<>();
        keys.addAll(keysOf(local));
        keys.addAll(keysOf(remote));
        try {
            for (String key : keys) {
                final boolean hasLocal = local.has(key);
                final boolean hasRemote = remote.has(key);
                if (!hasLocal) {
                    merged.put(key, remote.get(key));
                } else if (!hasRemote) {
                    merged.put(key, local.get(key));
                } else {
                    merged.put(key, mergeJsonValue(local.get(key), remote.get(key),
                            localUpdatedAt, localDeviceId,
                            remoteUpdatedAt, remoteDeviceId));
                }
            }
        } catch (JSONException exception) {
            throw new IOException("Could not merge quiz JSON values.", exception);
        }
        return merged;
    }

    private static JSONArray unionArrays(final JSONArray local, final JSONArray remote) {
        final TreeMap<String, Object> values = new TreeMap<>();
        addArrayValues(values, local);
        addArrayValues(values, remote);
        final JSONArray merged = new JSONArray();
        for (Object value : values.values()) {
            merged.put(value);
        }
        return merged;
    }

    private static void addArrayValues(final Map<String, Object> values, final JSONArray array) {
        for (int index = 0; index < array.length(); index++) {
            final Object value = array.opt(index);
            values.put(canonicalPrimitive(value), value);
        }
    }

    private static boolean hasOnlyStringOrNumberValues(final JSONArray array) {
        for (int index = 0; index < array.length(); index++) {
            final Object value = array.opt(index);
            if (!(value instanceof String) && !(value instanceof Number)) {
                return false;
            }
        }
        return true;
    }

    private static String canonicalPrimitive(final Object value) {
        if (value instanceof Number) {
            try {
                return "n:" + new BigDecimal(value.toString()).stripTrailingZeros().toPlainString();
            } catch (NumberFormatException ignored) {
                return "n:" + value;
            }
        }
        return "s:" + value;
    }

    private static List<String> keysOf(final JSONObject object) {
        final List<String> keys = new ArrayList<>();
        final java.util.Iterator<String> iterator = object.keys();
        while (iterator.hasNext()) {
            keys.add(iterator.next());
        }
        return keys;
    }

    private static JSONObject parseObject(final String value) {
        try {
            return new JSONObject(value);
        } catch (JSONException exception) {
            return null;
        }
    }

    private static HtmlStateStorageHelper.Entry preferred(
            final HtmlStateStorageHelper.Entry local, final String localDeviceId,
            final HtmlStateStorageHelper.Entry remote, final String remoteDeviceId) {
        return preferredValue(local, local.updatedAt, localDeviceId,
                remote, remote.updatedAt, remoteDeviceId) == local ? local : remote;
    }

    private static Object preferredValue(final Object local, final long localUpdatedAt,
            final String localDeviceId, final Object remote, final long remoteUpdatedAt,
            final String remoteDeviceId) {
        if (localUpdatedAt != remoteUpdatedAt) {
            return localUpdatedAt > remoteUpdatedAt ? local : remote;
        }
        final int deviceOrder = safe(localDeviceId).compareTo(safe(remoteDeviceId));
        if (deviceOrder != 0) {
            return deviceOrder > 0 ? local : remote;
        }
        return local.toString().compareTo(remote.toString()) >= 0 ? local : remote;
    }

    private static boolean same(final String first, final String second) {
        return first == null ? second == null : first.equals(second);
    }

    private static String safe(final String value) {
        return value == null ? "" : value;
    }
}
