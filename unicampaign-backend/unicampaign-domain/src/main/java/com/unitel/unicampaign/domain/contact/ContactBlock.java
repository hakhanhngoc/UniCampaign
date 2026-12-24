package com.unitel.unicampaign.domain.contact;

import java.time.Instant;

/** Một dòng LADS_CONTACT_BLOCK (V36). */
public record ContactBlock(long id, String isdn, ContactBlockType type, String note, Instant createdAt, String createdBy) {
}
