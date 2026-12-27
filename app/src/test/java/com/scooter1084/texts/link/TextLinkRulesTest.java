package com.scooter1084.texts.link;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;

/** The texting-app link's rules (docs/texting-app-link.md in the Household repo). Made-up numbers and words only. */
public class TextLinkRulesTest {

    // ---- Who may call ----

    @Test
    public void onlyHouseholdSignedWithItsKeyWhileDefaultMayCall() {
        assertTrue(TextLinkRules.mayCall("com.scooter.household.test", true, true));
        assertTrue(TextLinkRules.mayCall("com.scooter.household", true, true));
    }

    @Test
    public void otherAppsAreNotAllowed() {
        assertFalse(TextLinkRules.mayCall("com.example.sneaky", true, true));
        assertFalse(TextLinkRules.mayCall("com.scooter.household.fake", true, true));
        assertFalse(TextLinkRules.mayCall("com.scooter", true, true));
        assertFalse(TextLinkRules.mayCall(null, true, true));
        assertFalse(TextLinkRules.mayCall("", true, true));
    }

    @Test
    public void householdNameWithAnotherKeyIsNotAllowed() {
        assertFalse(TextLinkRules.mayCall("com.scooter.household.test", false, true));
        assertFalse(TextLinkRules.mayCall("com.scooter.household", false, true));
    }

    @Test
    public void notAllowedWhenThisIsNotTheDefaultTextingApp() {
        assertFalse(TextLinkRules.mayCall("com.scooter.household.test", true, false));
        assertFalse(TextLinkRules.mayCall("com.scooter.household", true, false));
    }

    @Test
    public void householdCertificateIsRecognised() {
        byte[] household = TextLinkRules.hexToBytes(TextLinkRules.HOUSEHOLD_CERT_SHA256);
        assertEquals(32, household.length);
        assertEquals((byte) 0xff, household[0]);
        assertEquals((byte) 0xb7, household[31]);
        byte[] other = household.clone();
        other[5] ^= 1;
        assertTrue(TextLinkRules.anyIsHouseholdCert(Arrays.asList(other, household)));
        assertFalse(TextLinkRules.anyIsHouseholdCert(Collections.singletonList(other)));
        assertFalse(TextLinkRules.anyIsHouseholdCert(Collections.emptyList()));
        assertFalse(TextLinkRules.anyIsHouseholdCert(null));
    }

    @Test
    public void theActionIsExact() {
        assertEquals("com.scooter.TEXT_LINK", TextLinkRules.ACTION);
        assertEquals("Scooter Texts", TextLinkRules.APP_NAME);
    }

    // ---- Limits ----

    @Test
    public void twentyCallsAMinuteThenBusy() {
        TextLinkRules.Limits limits = new TextLinkRules.Limits();
        long t = 1_000_000L;
        for (int i = 0; i < 20; i++) assertTrue("call " + (i + 1), limits.allowCall(t + i * 100));
        assertFalse(limits.allowCall(t + 2_500));
        assertFalse(limits.allowCall(t + 59_999));
        // A minute after the first call, one more is allowed again.
        assertTrue(limits.allowCall(t + 60_000));
        assertFalse(limits.allowCall(t + 60_050));
    }

    @Test
    public void tenSendsAnHourThenBusy() {
        TextLinkRules.Limits limits = new TextLinkRules.Limits();
        long t = 5_000_000L;
        for (int i = 0; i < 10; i++) assertTrue("send " + (i + 1), limits.allowSend(t + i * 60_000L));
        assertFalse(limits.allowSend(t + 30 * 60_000L));
        assertFalse(limits.allowSend(t + TextLinkRules.HOUR_MS - 1));
        assertTrue(limits.allowSend(t + TextLinkRules.HOUR_MS));
    }

    @Test
    public void callsAndSendsAreCountedApart() {
        TextLinkRules.Limits limits = new TextLinkRules.Limits();
        for (int i = 0; i < 20; i++) limits.allowCall(10);
        assertFalse(limits.allowCall(10));
        assertTrue(limits.allowSend(10));
    }

    @Test
    public void aClockThatJumpsBackDoesNotLockItForever() {
        TextLinkRules.Limits limits = new TextLinkRules.Limits();
        long future = 10 * TextLinkRules.HOUR_MS;
        for (int i = 0; i < 10; i++) limits.allowSend(future);
        assertFalse(limits.allowSend(future));
        assertTrue(limits.allowSend(1_000L));
    }

    // ---- The same requestId twice ----

    @Test
    public void sameRequestIdGetsTheFirstAnswerAgain() {
        TextLinkRules.Answers answers = new TextLinkRules.Answers();
        long t = 1_000L;
        assertNull(answers.get("send", "req-1", t));
        answers.put("send", "req-1", "ok", t);
        assertEquals("ok", answers.get("send", "req-1", t + 5_000));
        // A second answer for the same id never replaces the first.
        answers.put("send", "req-1", "failed", t + 6_000);
        assertEquals("ok", answers.get("send", "req-1", t + 7_000));
    }

    @Test
    public void aDraftIdIsNotASendId() {
        TextLinkRules.Answers answers = new TextLinkRules.Answers();
        answers.put("draft", "same-id", "ok", 0);
        assertNull(answers.get("send", "same-id", 1));
    }

    @Test
    public void requestIdsAreForgottenAfterADay() {
        TextLinkRules.Answers answers = new TextLinkRules.Answers();
        answers.put("send", "req-2", "ok", 0);
        assertEquals("ok", answers.get("send", "req-2", TextLinkRules.DAY_MS - 1));
        assertNull(answers.get("send", "req-2", TextLinkRules.DAY_MS));
        assertEquals(0, answers.size());
    }

    @Test
    public void answersSurviveTheAppRestarting() {
        TextLinkRules.Answers answers = new TextLinkRules.Answers();
        answers.put("send", "req-3", "ok", 100);
        answers.put("draft", "req-4", "hasDraft", 200);
        String saved = answers.save();
        TextLinkRules.Answers again = TextLinkRules.Answers.load(saved, 300);
        assertEquals("ok", again.get("send", "req-3", 400));
        assertEquals("hasDraft", again.get("draft", "req-4", 400));
        // Old ones are dropped on load.
        assertEquals(0, TextLinkRules.Answers.load(saved, 200 + TextLinkRules.DAY_MS).size());
        // Damaged text loads as nothing rather than crashing.
        assertEquals(0, TextLinkRules.Answers.load("junk\nmore\tjunk\n", 0).size());
        assertEquals(0, TextLinkRules.Answers.load(null, 0).size());
    }

    @Test
    public void oddRequestIdsAreNotRemembered() {
        TextLinkRules.Answers answers = new TextLinkRules.Answers();
        answers.put("send", null, "ok", 0);
        answers.put("send", "", "ok", 0);
        answers.put("send", "tab\there", "ok", 0);
        answers.put("send", "line\nbreak", "ok", 0);
        answers.put("send", new String(new char[101]).replace('\0', 'x'), "ok", 0);
        assertEquals(0, answers.size());
        assertNull(answers.get("send", null, 0));
    }

    @Test
    public void memoryStaysSmall() {
        TextLinkRules.Answers answers = new TextLinkRules.Answers();
        for (int i = 0; i < TextLinkRules.Answers.MAX_KEPT + 50; i++) answers.put("send", "id" + i, "ok", i);
        assertEquals(TextLinkRules.Answers.MAX_KEPT, answers.size());
        assertNull(answers.get("send", "id0", 10_000));
        assertEquals("ok", answers.get("send", "id" + (TextLinkRules.Answers.MAX_KEPT + 49), 10_000));
    }

    // ---- Drafts: never overwrite one he typed ----

    @Test
    public void draftGoesInWhenThereIsNone() {
        assertTrue(TextLinkRules.maySaveDraft(null, null));
        assertTrue(TextLinkRules.maySaveDraft("", null));
        assertTrue(TextLinkRules.maySaveDraft("", TextLinkRules.fingerprint("old words")));
    }

    @Test
    public void draftHeTypedIsNeverTouched() {
        assertFalse(TextLinkRules.maySaveDraft("See you at 6", null));
        // Household saved something else before; he has since changed it, so it's his now.
        assertFalse(TextLinkRules.maySaveDraft("On my way, 10 min", TextLinkRules.fingerprint("On my way")));
    }

    @Test
    public void draftHouseholdSavedEarlierMayBeReplaced() {
        assertTrue(TextLinkRules.maySaveDraft("On my way", TextLinkRules.fingerprint("On my way")));
    }

    @Test
    public void afterSendOnlyHouseholdsDraftWithTheSameWordsGoes() {
        String fp = TextLinkRules.fingerprint("On my way");
        assertTrue(TextLinkRules.removeDraftAfterSend("On my way", fp, "On my way"));
        assertFalse(TextLinkRules.removeDraftAfterSend("On my way", fp, "Running late"));
        assertFalse(TextLinkRules.removeDraftAfterSend("On my way!", fp, "On my way!"));
        assertFalse(TextLinkRules.removeDraftAfterSend("On my way", null, "On my way"));
        assertFalse(TextLinkRules.removeDraftAfterSend(null, fp, "On my way"));
    }

    @Test
    public void fingerprintIsSha256AndNotTheWords() {
        String fp = TextLinkRules.fingerprint("On my way");
        assertEquals(64, fp.length());
        assertFalse(fp.contains("way"));
        assertEquals(fp, TextLinkRules.fingerprint("On my way"));
        assertFalse(fp.equals(TextLinkRules.fingerprint("On my way.")));
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", TextLinkRules.fingerprint(""));
    }

    // ---- Opening from the note: the words once ----

    @Test
    public void sameWordsAlreadyInTheBoxAreNotAddedAgain() {
        assertFalse(TextLinkRules.shouldPutDraftInBox("On my way", "On my way"));
        assertTrue(TextLinkRules.shouldPutDraftInBox("", "On my way"));
        assertTrue(TextLinkRules.shouldPutDraftInBox(null, "On my way"));
        assertFalse(TextLinkRules.shouldPutDraftInBox("anything", ""));
        assertFalse(TextLinkRules.shouldPutDraftInBox("anything", null));
    }

    // ---- The number and the words ----

    @Test
    public void numbersAreTidied() {
        assertEquals("+15551234567", TextLinkRules.cleanNumber("+1 (555) 123-4567"));
        assertEquals("5551234567", TextLinkRules.cleanNumber("555.123.4567"));
        assertEquals("12345", TextLinkRules.cleanNumber("12345"));
    }

    @Test
    public void badNumbersAreRefused() {
        assertNull(TextLinkRules.cleanNumber(null));
        assertNull(TextLinkRules.cleanNumber(""));
        assertNull(TextLinkRules.cleanNumber("+"));
        assertNull(TextLinkRules.cleanNumber("12"));
        assertNull(TextLinkRules.cleanNumber("555-CALL-NOW"));
        assertNull(TextLinkRules.cleanNumber("1+5551234567"));
        assertNull(TextLinkRules.cleanNumber("5551234567;5559876543"));
        assertNull(TextLinkRules.cleanNumber("1234567890123456"));
    }

    @Test
    public void emptyWordsAreRefused() {
        assertNull(TextLinkRules.cleanBody(null));
        assertNull(TextLinkRules.cleanBody("   "));
        assertEquals("On my way", TextLinkRules.cleanBody("  On my way \n"));
    }
}
