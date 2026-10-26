package lu.fisch.canze.media;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class CallActionMatcherTest {

    @Test
    public void recognisesAnswerLabels() {
        String[] labels = {"Answer", "ANSWER", "Accept", "Annehmen", "R\u00e9pondre", "Contestar", "Rispondi", "Opnemen"};
        for (String label : labels) {
            assertEquals(label, CallActionMatcher.ROLE_ACCEPT, CallActionMatcher.roleOf(label));
        }
    }

    @Test
    public void recognisesDeclineLabels() {
        String[] labels = {"Decline", "Reject", "Hang up", "Ablehnen", "Refuser", "Rechazar", "Rifiuta", "Weigeren"};
        for (String label : labels) {
            assertEquals(label, CallActionMatcher.ROLE_DECLINE, CallActionMatcher.roleOf(label));
        }
    }

    @Test
    public void unrelatedLabelsHaveNoRole() {
        String[] labels = {null, "", "   ", "Call back", "Message", "Reply", "Mark as read"};
        for (String label : labels) {
            assertEquals(String.valueOf(label), CallActionMatcher.ROLE_NONE, CallActionMatcher.roleOf(label));
        }
    }

    @Test
    public void ambiguousLabelsHaveNoRole() {
        assertEquals(CallActionMatcher.ROLE_NONE, CallActionMatcher.roleOf("Accept or decline"));
    }

    @Test
    public void callStyleTypeDecidesRinging() {
        assertTrue(CallActionMatcher.isRinging(CallActionMatcher.CALL_TYPE_INCOMING, true, true));
        assertTrue(CallActionMatcher.isRinging(CallActionMatcher.CALL_TYPE_INCOMING, false, true));
        assertTrue(CallActionMatcher.isRinging(CallActionMatcher.CALL_TYPE_SCREENING, true, false));
        assertFalse(CallActionMatcher.isRinging(CallActionMatcher.CALL_TYPE_ONGOING, true, true));
        assertFalse(CallActionMatcher.isRinging(CallActionMatcher.CALL_TYPE_INCOMING, false, false));
    }

    @Test
    public void unknownTypeNeedsBothActions() {
        assertTrue(CallActionMatcher.isRinging(CallActionMatcher.CALL_TYPE_UNKNOWN, true, true));
        assertFalse(CallActionMatcher.isRinging(CallActionMatcher.CALL_TYPE_UNKNOWN, true, false));
        assertFalse(CallActionMatcher.isRinging(CallActionMatcher.CALL_TYPE_UNKNOWN, false, true));
    }

    @Test
    public void initialsUseFirstAndLastWord() {
        assertEquals("AS", CallActionMatcher.initials("Anna Schmidt"));
        assertEquals("A", CallActionMatcher.initials("anna"));
        assertEquals("JG", CallActionMatcher.initials("  Jean  Paul  Gaultier "));
        assertEquals("\u00c9D", CallActionMatcher.initials("\u00c9lodie Durand"));
    }

    @Test
    public void initialsSkipNonLetters() {
        assertEquals("?", CallActionMatcher.initials(null));
        assertEquals("?", CallActionMatcher.initials(""));
        assertEquals("?", CallActionMatcher.initials("   "));
        assertEquals("?", CallActionMatcher.initials("+49 171 2345678"));
        assertEquals("?", CallActionMatcher.initials("\uD83D\uDE00"));
        assertEquals("A", CallActionMatcher.initials("\uD83D\uDE00 Anna"));
    }

    @Test
    public void knowsCallingApps() {
        assertTrue(CallActionMatcher.isWhatsAppPackage("com.whatsapp"));
        assertTrue(CallActionMatcher.isWhatsAppPackage("com.whatsapp.w4b"));
        assertFalse(CallActionMatcher.isWhatsAppPackage("com.whatsapp.fake"));
        assertTrue(CallActionMatcher.isDialerPackage("com.google.android.dialer"));
        assertTrue(CallActionMatcher.isCallPackage("com.samsung.android.incallui"));
        assertFalse(CallActionMatcher.isCallPackage("com.spotify.music"));
        assertFalse(CallActionMatcher.isCallPackage(null));
    }
}
