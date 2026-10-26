package lu.fisch.canze.media;

import java.util.Locale;

/**
 * Pure decisions behind call detection, free of Android types so they can be unit tested:
 * which notification action answers and which declines, whether a call still rings, which
 * apps place calls, and the initials shown when a caller has no photo.
 */
public final class CallActionMatcher {

    public static final int ROLE_NONE = 0;
    public static final int ROLE_ACCEPT = 1;
    public static final int ROLE_DECLINE = 2;

    /** Values of Notification.CallStyle's "android.callType" extra (Android 12+). */
    public static final int CALL_TYPE_UNKNOWN = 0;
    public static final int CALL_TYPE_INCOMING = 1;
    public static final int CALL_TYPE_ONGOING = 2;
    public static final int CALL_TYPE_SCREENING = 3;

    private static final int MAX_LABEL_LENGTH = 64;
    private static final int MAX_NAME_LENGTH = 128;
    private static final String UNKNOWN_INITIALS = "?";

    /** Lower-case fragments of "answer" buttons: en, de, fr, es, it, nl. */
    private static final String[] ACCEPT_WORDS = {
            "answer", "accept", "pick up",
            "annehmen", "antworten", "abheben",
            "r\u00e9pondre", "repondre", "d\u00e9crocher", "decrocher",
            "contestar", "responder", "aceptar",
            "rispondi", "accetta",
            "opnemen", "aannemen", "beantwoorden"
    };

    /** Lower-case fragments of "decline" buttons: en, de, fr, es, it, nl. */
    private static final String[] DECLINE_WORDS = {
            "decline", "reject", "dismiss", "ignore", "hang up", "end call",
            "ablehnen", "abweisen", "auflegen",
            "refuser", "rejeter", "raccrocher", "ignorer",
            "rechazar", "colgar", "ignorar",
            "rifiuta", "riaggancia",
            "weigeren", "afwijzen", "ophangen", "negeren"
    };

    private static final String[] WHATSAPP_PACKAGES = {"com.whatsapp", "com.whatsapp.w4b"};

    private static final String[] DIALER_PACKAGES = {
            "com.google.android.dialer",
            "com.android.dialer",
            "com.android.incallui",
            "com.android.phone",
            "com.android.server.telecom",
            "com.samsung.android.dialer",
            "com.samsung.android.incallui",
            "com.asus.asusincallui"
    };

    private CallActionMatcher() {
    }

    // ------------------------------------------------------------------ actions

    /** @return ROLE_ACCEPT, ROLE_DECLINE, or ROLE_NONE for unrelated or ambiguous labels */
    public static int roleOf(String label) {
        if (label == null) return ROLE_NONE;
        String text = label.trim().toLowerCase(Locale.ROOT);
        if (text.isEmpty() || text.length() > MAX_LABEL_LENGTH) return ROLE_NONE;
        boolean accept = containsAny(text, ACCEPT_WORDS);
        boolean decline = containsAny(text, DECLINE_WORDS);
        if (accept == decline) return ROLE_NONE;
        return accept ? ROLE_ACCEPT : ROLE_DECLINE;
    }

    /**
     * CallStyle notifications say outright whether they ring. Older ones only ring while
     * they offer both an answer and a decline button.
     */
    public static boolean isRinging(int callType, boolean hasAccept, boolean hasDecline) {
        switch (callType) {
            case CALL_TYPE_INCOMING:
            case CALL_TYPE_SCREENING:
                return hasAccept || hasDecline;
            case CALL_TYPE_ONGOING:
                return false;
            default:
                return hasAccept && hasDecline;
        }
    }

    // ------------------------------------------------------------------ apps

    public static boolean isWhatsAppPackage(String packageName) {
        return listContains(WHATSAPP_PACKAGES, packageName);
    }

    public static boolean isDialerPackage(String packageName) {
        return listContains(DIALER_PACKAGES, packageName);
    }

    public static boolean isCallPackage(String packageName) {
        return isWhatsAppPackage(packageName) || isDialerPackage(packageName);
    }

    // ------------------------------------------------------------------ initials

    /** First letters of the first and last word; "?" when the name has no letters. */
    public static String initials(String name) {
        if (name == null) return UNKNOWN_INITIALS;
        String text = name.trim();
        if (text.isEmpty()) return UNKNOWN_INITIALS;
        if (text.length() > MAX_NAME_LENGTH) text = text.substring(0, MAX_NAME_LENGTH);
        String[] words = text.split("\\s+");
        String first = leadingLetter(words[0]);
        String last = words.length > 1 ? leadingLetter(words[words.length - 1]) : "";
        if (first.isEmpty()) {
            first = last;
            last = "";
        }
        if (first.isEmpty()) return UNKNOWN_INITIALS;
        return (first + last).toUpperCase(Locale.ROOT);
    }

    private static String leadingLetter(String word) {
        if (word == null || word.isEmpty()) return "";
        int codePoint = word.codePointAt(0);
        return Character.isLetter(codePoint) ? new String(Character.toChars(codePoint)) : "";
    }

    // ------------------------------------------------------------------ helpers

    private static boolean containsAny(String text, String[] fragments) {
        for (String fragment : fragments) {
            if (text.contains(fragment)) return true;
        }
        return false;
    }

    private static boolean listContains(String[] list, String value) {
        if (value == null) return false;
        for (String item : list) {
            if (item.equals(value)) return true;
        }
        return false;
    }
}
