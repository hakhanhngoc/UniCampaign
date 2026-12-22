package com.unitel.unicampaign.infra.audit;

import com.unitel.unicampaign.domain.audit.external.ExternalCallRecord;
import com.unitel.unicampaign.domain.audit.external.ExternalCallSink;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Sink giữ bản ghi trong bộ nhớ để test kiểm nội dung nhật ký gọi ngoài. */
public final class RecordingSink implements ExternalCallSink {

    public final List<ExternalCallRecord> records = new CopyOnWriteArrayList<>();

    @Override
    public void record(ExternalCallRecord r) {
        records.add(r);
    }

    public ExternalCallRecord only() {
        if (records.size() != 1) {
            throw new AssertionError("Cần đúng 1 bản ghi, có " + records.size() + ": " + records);
        }
        return records.get(0);
    }
}
