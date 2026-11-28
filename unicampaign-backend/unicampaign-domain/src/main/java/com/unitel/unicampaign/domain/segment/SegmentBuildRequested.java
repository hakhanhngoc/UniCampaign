package com.unitel.unicampaign.domain.segment;

/** Phát khi tạo tệp QUERY; {@link SegmentBuildListener} xử lý sau khi transaction tạo tệp đã commit. */
public record SegmentBuildRequested(long segmentId) {
}
