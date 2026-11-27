package com.unitel.unicampaign.domain.auth;

import com.unitel.unicampaign.domain.user.AppUser;

import java.time.Duration;

/**
 * Port phát access token. Implementation ở unicampaign-web (JwtUtil) để domain không phụ thuộc thư viện JWT.
 */
public interface TokenIssuer {

    IssuedAccessToken issueAccessToken(AppUser user, Long sessionId);

    Duration refreshTokenTtl();
}
