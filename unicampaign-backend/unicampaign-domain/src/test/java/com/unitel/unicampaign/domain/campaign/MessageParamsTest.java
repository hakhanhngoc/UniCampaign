package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignJson.TrackingLink;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Mã link tracking trong nội dung tin")
class MessageParamsTest {

    private static final TrackingLink LINK = new TrackingLink("mtung", "https://abc.xyz");
    private static final TrackingLink PROMO = new TrackingLink("Xem ưu đãi", "https://unitel.la/km?p=$1");

    @Test
    @DisplayName("Văn bản hiển thị: không trống, ≤ 100 ký tự, không ngoặc nhọn / xuống dòng; URL: http(s)://, không khoảng trắng")
    void textAndUrl() {
        assertThat(MessageParams.validText("mtung")).isTrue();
        assertThat(MessageParams.validText("Xem ưu đãi: 50%")).isTrue();
        assertThat(MessageParams.validText("ລິ້ງ")).isTrue();
        assertThat(MessageParams.validText("  ")).isFalse();
        assertThat(MessageParams.validText("a{b")).isFalse();
        assertThat(MessageParams.validText("dòng 1\ndòng 2")).isFalse();
        assertThat(MessageParams.validText("x".repeat(MessageParams.MAX_TEXT_LENGTH + 1))).isFalse();
        assertThat(MessageParams.validText(null)).isFalse();
        assertThat(MessageParams.validUrl("https://abc.xyz/a?b=1|2")).isTrue();
        assertThat(MessageParams.validUrl("abc.xyz")).isFalse();
        assertThat(MessageParams.validUrl("ftp://abc.xyz")).isFalse();
        assertThat(MessageParams.validUrl("https://a b.xyz")).isFalse();
        assertThat(MessageParams.validUrl("https://abc.xyz/" + "x".repeat(MessageParams.MAX_URL_LENGTH))).isFalse();
    }

    @Test
    @DisplayName("Mã lạ: không khớp văn bản của link nào (phân biệt hoa thường, bỏ khoảng trắng hai đầu); giữ cách viết, không trùng")
    void unknownTokens() {
        String text = "{{mtung}} {{ mtung }} {{Xem ưu đãi}} {{MTUNG}} {{name}} {{}} {{name}} {chỉ ngoặc đơn}";
        assertThat(MessageParams.unknownTokens(text, List.of(LINK, PROMO)))
                .containsExactly("{{MTUNG}}", "{{name}}", "{{}}");
        assertThat(MessageParams.unknownTokens("{{mtung}}", null)).containsExactly("{{mtung}}");
        assertThat(MessageParams.unknownTokens(null, List.of(LINK))).isEmpty();
    }

    @Test
    @DisplayName("Link được dùng: theo thứ tự xuất hiện trong tiêu đề rồi nội dung, không trùng; link chưa dùng bị bỏ")
    void usedLinks() {
        assertThat(MessageParams.usedLinks(List.of(LINK, PROMO, new TrackingLink("thừa", "https://t.la")),
                "Ưu đãi {{Xem ưu đãi}}", "Bấm {{mtung}} rồi {{ Xem ưu đãi }}")).containsExactly(PROMO, LINK);
        assertThat(MessageParams.usedLinks(List.of(LINK), (String) null)).isEmpty();
    }

    @Test
    @DisplayName("render: thay {{văn bản}} bằng link tracking, giữ nguyên mã lạ và phần còn lại (kể cả ký tự $ \\)")
    void render() {
        String text = "Bấm {{mtung}} hoặc {{ Xem ưu đãi }} nhé {{name}}";
        assertThat(MessageParams.render(text, List.of(LINK, PROMO), l -> "[" + l.url() + "]"))
                .isEqualTo("Bấm [https://abc.xyz] hoặc [https://unitel.la/km?p=$1] nhé {{name}}");
        assertThat(MessageParams.render("Không có mã", List.of(LINK), l -> "x")).isEqualTo("Không có mã");
        assertThat(MessageParams.render(null, List.of(LINK), l -> "x")).isNull();
        assertThat(MessageParams.render("{{mtung}}", List.of(LINK), l -> "a$1\\b")).isEqualTo("a$1\\b");
    }

    @Test
    @DisplayName("displayText: mã link thành văn bản hiển thị — {{mtung}} đếm 5 ký tự, không phải 9")
    void displayText() {
        assertThat(MessageParams.displayText("{{mtung}}", List.of(LINK))).isEqualTo("mtung").hasSize(5);
        assertThat(MessageParams.displayText("Bấm {{ Xem ưu đãi }}, {{name}}", List.of(LINK, PROMO)))
                .isEqualTo("Bấm Xem ưu đãi, {{name}}");
    }
}
