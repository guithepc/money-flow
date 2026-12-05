package com.pctheone.money_flow.services;

import com.pctheone.money_flow.dto.OwnerDataExportDTO;
import com.pctheone.money_flow.dto.OwnerProfileDTO;

import java.util.Optional;

public interface OwnerService {
    Optional<Integer> registerOwner(String name, String email, String pass, String acceptedTermsVersion);

    OwnerProfileDTO getProfile(Integer ownerId);

    void acceptTerms(Integer ownerId, String termsVersion);

    void deleteOwner(Integer ownerId, String password);

    OwnerDataExportDTO exportData(Integer ownerId);
}
