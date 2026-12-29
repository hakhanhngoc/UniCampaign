package com.unitel.unicampaign.api.campaign;

import com.unitel.unicampaign.api.campaign.dto.CampaignDtos.ActionStatDto;
import com.unitel.unicampaign.domain.campaign.Campaign;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.Channel;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.GroupMode;
import com.unitel.unicampaign.domain.campaign.CampaignJson.ActionGroup;
import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignAction;
import com.unitel.unicampaign.domain.pricing.ActionType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ActionStatDtoTest {

    static CampaignAction action(String id, ActionType type) {
        return new CampaignAction(id, type, 0, null, null, "x", null, null, null, null, null, null, null);
    }

    @Test
    @DisplayName("Mỗi hành động của nhóm không đối chứng một dòng theo thứ tự; số liệu theo ACTION_ID, chưa gửi thì 0; mở / click / chuyển đổi 0, uplift null")
    void perAction() {
        Campaign c = new Campaign();
        c.setActionGroups(List.of(
                new ActionGroup("gA", "Nhóm A", 90, false, GroupMode.SEQUENTIAL,
                        List.of(action("a1", ActionType.NOTIFICATION_SMS), action(null, ActionType.ADD_DATA))),
                new ActionGroup("gC", "Đối chứng", 10, true, GroupMode.SEQUENTIAL, List.of(action("c1", ActionType.NOTIFICATION_SMS)))));

        List<ActionStatDto> rows = ActionStatDto.of(c, Map.of("a1", new long[]{7, 2, 1, 3, 0}, "c1", new long[]{9, 9, 9, 9, 9}));

        assertThat(rows).hasSize(2);
        ActionStatDto sms = rows.get(0);
        assertThat(sms.actionId()).isEqualTo("a1");
        assertThat(sms.step()).isEqualTo(1);
        assertThat(sms.channel()).isEqualTo(Channel.SMS);
        assertThat(new long[]{sms.sent(), sms.failed(), sms.pending(), sms.skipped()}).containsExactly(7, 2, 1, 3);
        assertThat(sms.opens()).isZero();
        assertThat(sms.uplift()).isNull();
        ActionStatDto gift = rows.get(1);
        assertThat(gift.actionId()).as("khoá theo vị trí khi thiếu id").isEqualTo("g0a1");
        assertThat(gift.channel()).isNull();
        assertThat(gift.sent()).isZero();
    }
}
