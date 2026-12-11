package com.kavach.app;

import android.provider.CallLog;
import android.provider.Telephony;

/** Platform constants prevent mistaking API names for provider column names. */
public final class ProviderSchema {
    private ProviderSchema() {}
    public static String[] callColumns() {
        return new String[]{CallLog.Calls._ID, CallLog.Calls.DATE, CallLog.Calls.NUMBER,
                CallLog.Calls.CACHED_NAME, CallLog.Calls.TYPE, CallLog.Calls.DURATION};
    }
    public static String[] smsColumns() {
        return new String[]{Telephony.Sms._ID, Telephony.Sms.DATE, Telephony.Sms.ADDRESS,
                Telephony.Sms.BODY, Telephony.Sms.TYPE};
    }
}
