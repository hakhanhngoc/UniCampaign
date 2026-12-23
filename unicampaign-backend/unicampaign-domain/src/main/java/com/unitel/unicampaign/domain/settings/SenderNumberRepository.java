package com.unitel.unicampaign.domain.settings;

import com.unitel.unicampaign.domain.campaign.CampaignEnums.Channel;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface SenderNumberRepository extends JpaRepository<SenderNumber, Long> {

    List<SenderNumber> findAllByOrderByIdAsc();

    /** Mã duy nhất trong một kênh (V19), không phân biệt hoa thường. */
    boolean existsByChannelAndCodeIgnoreCase(Channel channel, String code);

    boolean existsByChannelAndCodeIgnoreCaseAndIdNot(Channel channel, String code, Long id);

    /** Brand WhatsApp theo khoá webhook (V31). */
    Optional<SenderNumber> findByWaWebhookToken(String waWebhookToken);
}
