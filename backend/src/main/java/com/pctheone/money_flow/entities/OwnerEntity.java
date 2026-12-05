package com.pctheone.money_flow.entities;

import com.pctheone.money_flow.enums.OnboardingStepEnum;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;

@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "owner")
public class OwnerEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "owner_id")
    private Integer ownerId;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false)
    private String email;

    @Column(name = "password_hash", columnDefinition = "CHAR(60)", nullable = false)
    @JdbcTypeCode(SqlTypes.CHAR)
    private String passwordHash;

    //---- "pt" / "en". Null for owners that never went through onboarding.
    @Column(length = 2)
    private String language;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.NAMED_ENUM)
    @Column(name = "onboarding_step", nullable = false, columnDefinition = "onboarding_step")
    private OnboardingStepEnum onboardingStep = OnboardingStepEnum.LANGUAGE;

    //---- Last password reset, truncated to seconds. JWTs issued before it are rejected (AuthService.validateToken).
    @Column(name = "password_changed_at")
    private LocalDateTime passwordChangedAt;

    //---- Consent record: when the owner accepted the terms/privacy policy and which version (LegalTerms.CURRENT_VERSION).
    //---- Null for owners created before #28; they are asked to accept on their next login.
    @Column(name = "terms_accepted_at")
    private LocalDateTime termsAcceptedAt;

    @Column(name = "terms_version", length = 20)
    private String termsVersion;
}
