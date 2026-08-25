package com.aiagent.platform.crm;

/** Thrown the first time a CRM token actually needs to be encrypted/decrypted with no (or an invalid) {@code APP_CRM_ENCRYPTION_KEY} configured -- never at application startup, so an environment that never connects a CRM keeps working without it set. */
public class CrmEncryptionNotConfiguredException extends RuntimeException {

    public CrmEncryptionNotConfiguredException(String message) {
        super(message);
    }
}
