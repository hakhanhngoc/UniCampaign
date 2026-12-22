package com.unitel.unicampaign.domain.audit.external;

/**
 * Nơi nhận nhật ký gọi hệ thống ngoài. Bản cài đặt ghi bất đồng bộ và không bao giờ ném lỗi: ghi nhật ký hỏng không
 * được làm hỏng lần gọi thật.
 */
@FunctionalInterface
public interface ExternalCallSink {

    /** Không ghi gì — mặc định của client khi chạy ngoài Spring (unit test). */
    ExternalCallSink NOOP = r -> {
    };

    void record(ExternalCallRecord r);
}
