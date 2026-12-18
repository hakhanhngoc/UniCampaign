package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignJson.TrackingLink;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Link tracking trong nội dung / tiêu đề tin (SRS 3.2.3.6). Nút "Chèn link tracking" của wizard lưu cặp
 * {@code văn bản hiển thị → URL gốc} vào {@code trackingLinks} của hành động và chèn {@code {{văn bản}}} vào nội dung
 * (vd {@code {{mtung}}} → {@code https://abc.xyz}). Người nhận thấy văn bản hiển thị, bấm vào thì qua link tracking
 * riêng của từng thuê bao rồi chuyển hướng tới URL gốc; engine đợt 3 dựng phần đó lúc gửi ({@link #render}). Số ký tự
 * của tin tính theo văn bản hiển thị ({@link #displayText}). Mã không khớp link nào của hành động (vd {@code {{name}}})
 * không được hỗ trợ: gửi duyệt → 400. URL gõ tay vào nội dung không được theo dõi.
 */
public final class MessageParams {

    public static final int MAX_LINKS = 10;
    public static final int MAX_TEXT_LENGTH = 100;
    public static final int MAX_URL_LENGTH = 2000;

    /** {@code {{ văn bản }}} trên một dòng; khoảng trắng hai đầu bỏ qua khi so với link. FE dùng cùng biểu thức. */
    static final Pattern TOKEN = Pattern.compile("\\{\\{([^{}\\r\\n]*)}}");
    private static final Pattern TEXT = Pattern.compile("[^{}\\r\\n]+");
    private static final Pattern URL = Pattern.compile("https?://[^\\s{}]+", Pattern.CASE_INSENSITIVE);

    private MessageParams() {
    }

    /** Văn bản hiển thị: không trống, tối đa {@value #MAX_TEXT_LENGTH} ký tự, không ngoặc nhọn, không xuống dòng. */
    public static boolean validText(String text) {
        if (text == null) {
            return false;
        }
        String t = text.strip();
        return !t.isEmpty() && t.length() <= MAX_TEXT_LENGTH && TEXT.matcher(t).matches();
    }

    /** URL gốc: http(s)://, không khoảng trắng, không ngoặc nhọn, tối đa {@value #MAX_URL_LENGTH} ký tự. */
    public static boolean validUrl(String url) {
        return url != null && url.length() <= MAX_URL_LENGTH && URL.matcher(url).matches();
    }

    /**
     * Mã trong {@code text} không khớp văn bản hiển thị của link nào (so chính xác, bỏ khoảng trắng hai đầu); giữ nguyên
     * cách viết của người dùng (vd {@code {{name}}}), không trùng, theo thứ tự xuất hiện.
     */
    public static List<String> unknownTokens(String text, Collection<TrackingLink> links) {
        if (text == null || text.indexOf("{{") < 0) {
            return List.of();
        }
        Map<String, TrackingLink> byText = byText(links);
        Set<String> out = new LinkedHashSet<>();
        Matcher m = TOKEN.matcher(text);
        while (m.find()) {
            if (!byText.containsKey(m.group(1).strip())) {
                out.add(m.group());
            }
        }
        return new ArrayList<>(out);
    }

    /** Các link thực sự được dùng trong {@code texts} (engine chỉ tạo bản ghi tracking cho những link này). */
    public static List<TrackingLink> usedLinks(Collection<TrackingLink> links, String... texts) {
        Map<String, TrackingLink> byText = byText(links);
        Set<TrackingLink> out = new LinkedHashSet<>();
        for (String text : texts) {
            if (text == null || text.indexOf("{{") < 0) {
                continue;
            }
            Matcher m = TOKEN.matcher(text);
            while (m.find()) {
                TrackingLink l = byText.get(m.group(1).strip());
                if (l != null) {
                    out.add(l);
                }
            }
        }
        return new ArrayList<>(out);
    }

    /**
     * Thay mỗi {@code {{văn bản}}} khớp link bằng {@code tracked.apply(link)}: engine đợt 3 gọi lúc gửi, cho từng thuê
     * bao, với tiêu đề và nội dung, và tự dựng phần hiển thị theo kênh (Email: thẻ {@code <a>} có chữ là
     * {@code link.text()}). Mã khác giữ nguyên: gửi duyệt đã chặn chúng.
     */
    public static String render(String text, Collection<TrackingLink> links, Function<TrackingLink, String> tracked) {
        if (text == null || text.indexOf("{{") < 0) {
            return text;
        }
        Map<String, TrackingLink> byText = byText(links);
        Matcher m = TOKEN.matcher(text);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            TrackingLink l = byText.get(m.group(1).strip());
            m.appendReplacement(sb, Matcher.quoteReplacement(l == null ? m.group() : tracked.apply(l)));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /** Nội dung như người nhận đọc: mỗi mã link thay bằng văn bản hiển thị của nó (để đếm ký tự). */
    public static String displayText(String text, Collection<TrackingLink> links) {
        return render(text, links, l -> l.text().strip());
    }

    /** Link theo văn bản hiển thị (đã strip); văn bản sai hoặc trùng giữ link đầu tiên (gửi duyệt đã báo lỗi). */
    private static Map<String, TrackingLink> byText(Collection<TrackingLink> links) {
        Map<String, TrackingLink> out = new LinkedHashMap<>();
        if (links != null) {
            for (TrackingLink l : links) {
                if (l != null && validText(l.text())) {
                    out.putIfAbsent(l.text().strip(), l);
                }
            }
        }
        return out;
    }
}
