package com.scooter1084.texts.link;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The rules of the texting-app link (Scooter Household asks Scooter Texts to save a draft or send a text), kept free of
 * Android so they can be unit-tested. The contract is docs/texting-app-link.md in the Household repo.
 *
 * Nothing here keeps or logs the words of a text: a Household draft is remembered only by a fingerprint (SHA-256).
 */
public final class TextLinkRules {
    private TextLinkRules() {}

    public static final String ACTION = "com.scooter.TEXT_LINK";
    public static final String APP_NAME = "Scooter Texts";

    public static final String HOUSEHOLD_TEST = "com.scooter.household.test";
    public static final String HOUSEHOLD_PLAY = "com.scooter.household";
    /** Household's signing certificate, SHA-256. */
    public static final String HOUSEHOLD_CERT_SHA256 =
        "ff8154de8bb91258365d5ac363382a3dfa19700ec8843727ff93f7d93aad38b7";

    public static final String HELLO = "hello";
    public static final String DRAFT = "draft";
    public static final String SEND = "send";

    public static final String OK = "ok";
    public static final String NOT_ALLOWED = "notAllowed";
    public static final String HAS_DRAFT = "hasDraft";
    public static final String NO_SERVICE = "noService";
    public static final String BAD_NUMBER = "badNumber";
    public static final String FAILED = "failed";
    public static final String BUSY = "busy";

    public static final int CALLS_PER_MINUTE = 20;
    public static final int SENDS_PER_HOUR = 10;
    public static final long MINUTE_MS = 60_000L;
    public static final long HOUR_MS = 60 * MINUTE_MS;
    public static final long DAY_MS = 24 * HOUR_MS;

    // ---- Who may call ----

    public static boolean isHouseholdPackage(String pkg) {
        return HOUSEHOLD_TEST.equals(pkg) || HOUSEHOLD_PLAY.equals(pkg);
    }

    /**
     * Only Household (either build), signed with Household's key, and only while this app is the phone's default
     * texting app.
     */
    public static boolean mayCall(String pkg, boolean signedByHousehold, boolean isDefaultTextingApp) {
        return isHouseholdPackage(pkg) && signedByHousehold && isDefaultTextingApp;
    }

    /** True when one of these certificate SHA-256 values is Household's (used where hasSigningCertificate is missing). */
    public static boolean anyIsHouseholdCert(List<byte[]> certSha256s) {
        if (certSha256s == null) return false;
        byte[] wanted = hexToBytes(HOUSEHOLD_CERT_SHA256);
        for (byte[] cert : certSha256s) {
            if (cert != null && MessageDigest.isEqual(cert, wanted)) return true;
        }
        return false;
    }

    public static byte[] hexToBytes(String hex) {
        if (hex == null || hex.length() % 2 != 0) throw new IllegalArgumentException("bad hex");
        byte[] out = new byte[hex.length() / 2];
        for (int i = 0; i < out.length; i++) {
            int hi = Character.digit(hex.charAt(2 * i), 16);
            int lo = Character.digit(hex.charAt(2 * i + 1), 16);
            if (hi < 0 || lo < 0) throw new IllegalArgumentException("bad hex");
            out[i] = (byte) ((hi << 4) | lo);
        }
        return out;
    }

    // ---- The number and the words ----

    /**
     * The phone number with spaces, dashes, dots and brackets taken out: digits, maybe one + in front, 3 to 15
     * digits. Null when it isn't a phone number (reply badNumber).
     */
    public static String cleanNumber(String raw) {
        if (raw == null) return null;
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c >= '0' && c <= '9') out.append(c);
            else if (c == '+' && out.length() == 0) out.append(c);
            else if (c == ' ' || c == '-' || c == '.' || c == '(' || c == ')' || c == ' ') continue;
            else return null;
        }
        int digits = out.length() - (out.length() > 0 && out.charAt(0) == '+' ? 1 : 0);
        return digits >= 3 && digits <= 15 ? out.toString() : null;
    }

    /** The words as they'll be saved and sent: trimmed; null when there are none. */
    public static String cleanBody(String raw) {
        if (raw == null) return null;
        String body = raw.trim();
        return body.isEmpty() ? null : body;
    }

    /** SHA-256 of the words, in hex. Used to recognise a Household draft without keeping its words a second time. */
    public static String fingerprint(String body) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(body.getBytes(StandardCharsets.UTF_8));
            StringBuilder out = new StringBuilder(hash.length * 2);
            for (byte b : hash) out.append(String.format("%02x", b & 0xff));
            return out.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    // ---- Drafts ----

    /** True when the draft in a conversation is the one Household saved (same words as the fingerprint kept for it). */
    public static boolean isHouseholdDraft(String draftBody, String householdFingerprint) {
        return draftBody != null && !draftBody.isEmpty() && householdFingerprint != null
            && householdFingerprint.equals(fingerprint(draftBody));
    }

    /**
     * May Household's draft go in? Yes when the conversation has no draft or holds the draft Household saved before.
     * A draft he typed himself is never touched (reply hasDraft).
     */
    public static boolean maySaveDraft(String existingDraft, String householdFingerprint) {
        return existingDraft == null || existingDraft.isEmpty() || isHouseholdDraft(existingDraft, householdFingerprint);
    }

    /** After a send: remove the draft only when it is Household's AND holds the same words that were sent. */
    public static boolean removeDraftAfterSend(String draftBody, String householdFingerprint, String sentBody) {
        return isHouseholdDraft(draftBody, householdFingerprint) && draftBody.equals(sentBody);
    }

    /**
     * Opening a conversation (for example from Household's note, ACTION_SENDTO with sms_body): put the saved draft in
     * the typing box only when the box doesn't already hold those exact words, so they never show twice.
     */
    public static boolean shouldPutDraftInBox(String boxText, String draft) {
        return draft != null && !draft.isEmpty() && !draft.equals(boxText);
    }

    // ---- Limits: 20 calls a minute, 10 sends an hour ----

    public static final class Limits {
        private final int callsPerWindow;
        private final long callWindowMs;
        private final int sendsPerWindow;
        private final long sendWindowMs;
        private final ArrayDeque<Long> calls = new ArrayDeque<>();
        private final ArrayDeque<Long> sends = new ArrayDeque<>();

        public Limits() {
            this(CALLS_PER_MINUTE, MINUTE_MS, SENDS_PER_HOUR, HOUR_MS);
        }

        public Limits(int callsPerWindow, long callWindowMs, int sendsPerWindow, long sendWindowMs) {
            this.callsPerWindow = callsPerWindow;
            this.callWindowMs = callWindowMs;
            this.sendsPerWindow = sendsPerWindow;
            this.sendWindowMs = sendWindowMs;
        }

        /** Counts one call; false (busy) when there were already 20 in the last minute. */
        public synchronized boolean allowCall(long now) {
            return take(calls, callsPerWindow, callWindowMs, now);
        }

        /** Counts one send; false (busy) when there were already 10 in the last hour. */
        public synchronized boolean allowSend(long now) {
            return take(sends, sendsPerWindow, sendWindowMs, now);
        }

        private static boolean take(ArrayDeque<Long> times, int max, long windowMs, long now) {
            while (!times.isEmpty() && (now - times.peekFirst() >= windowMs || times.peekFirst() > now)) {
                times.pollFirst();
            }
            if (times.size() >= max) return false;
            times.addLast(now);
            return true;
        }
    }

    // ---- The same requestId twice gets the first answer again (kept a day) ----

    public static final class Answers {
        static final int MAX_KEPT = 5000;
        private final LinkedHashMap<String, long[]> times = new LinkedHashMap<>();
        private final Map<String, String> answers = new LinkedHashMap<>();

        /** A requestId we can remember: present, short, and plain (no tabs or line breaks). */
        public static boolean isUsableId(String requestId) {
            if (requestId == null || requestId.isEmpty() || requestId.length() > 100) return false;
            for (int i = 0; i < requestId.length(); i++) {
                if (Character.isISOControl(requestId.charAt(i))) return false;
            }
            return true;
        }

        private static String key(String method, String requestId) {
            return method + ":" + requestId;
        }

        /** The first answer to this method + requestId, or null when it's new (or older than a day). */
        public synchronized String get(String method, String requestId, long now) {
            forgetOld(now);
            if (!isUsableId(requestId)) return null;
            return answers.get(key(method, requestId));
        }

        public synchronized void put(String method, String requestId, String answer, long now) {
            if (!isUsableId(requestId) || answer == null) return;
            String key = key(method, requestId);
            if (answers.containsKey(key)) return;
            times.put(key, new long[] {now});
            answers.put(key, answer);
            while (answers.size() > MAX_KEPT) {
                String oldest = times.keySet().iterator().next();
                times.remove(oldest);
                answers.remove(oldest);
            }
        }

        public synchronized int size() {
            return answers.size();
        }

        private void forgetOld(long now) {
            List<String> old = new ArrayList<>();
            for (Map.Entry<String, long[]> e : times.entrySet()) {
                long at = e.getValue()[0];
                if (now - at >= DAY_MS || at > now + DAY_MS) old.add(e.getKey());
            }
            for (String key : old) {
                times.remove(key);
                answers.remove(key);
            }
        }

        /** One line per answer: time, tab, key, tab, answer. Request ids and answers only, never the words. */
        public synchronized String save() {
            StringBuilder out = new StringBuilder();
            for (Map.Entry<String, long[]> e : times.entrySet()) {
                out.append(e.getValue()[0]).append('\t').append(e.getKey()).append('\t')
                    .append(answers.get(e.getKey())).append('\n');
            }
            return out.toString();
        }

        public static Answers load(String saved, long now) {
            Answers a = new Answers();
            if (saved == null) return a;
            for (String line : saved.split("\n")) {
                String[] parts = line.split("\t");
                if (parts.length != 3) continue;
                try {
                    long at = Long.parseLong(parts[0]);
                    a.times.put(parts[1], new long[] {at});
                    a.answers.put(parts[1], parts[2]);
                } catch (NumberFormatException skip) {
                    // a damaged line is just forgotten
                }
            }
            a.forgetOld(now);
            return a;
        }
    }
}
