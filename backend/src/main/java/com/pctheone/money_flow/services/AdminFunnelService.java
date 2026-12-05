package com.pctheone.money_flow.services;

import com.pctheone.money_flow.dto.AdminFunnelDTO;
import com.pctheone.money_flow.repositories.MetricsRepository;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

@Service
public class AdminFunnelService {

    private static final AdminFunnelDTO.Cohort EMPTY = new AdminFunnelDTO.Cohort(null, 0, 0, 0, 0, 0, 0, null);

    private final MetricsRepository metrics;

    public AdminFunnelService(MetricsRepository metrics) {
        this.metrics = metrics;
    }

    public AdminFunnelDTO collect() {
        AdminFunnelDTO.Cohort total = EMPTY;
        List<AdminFunnelDTO.Cohort> weeks = new ArrayList<>();
        for (Object[] row : metrics.activationFunnel()) {
            AdminFunnelDTO.Cohort cohort = toCohort(row);
            if (cohort.week() == null)
                total = cohort;
            else
                weeks.add(cohort);
        }
        return new AdminFunnelDTO(total, weeks);
    }

    private AdminFunnelDTO.Cohort toCohort(Object[] row) {
        return new AdminFunnelDTO.Cohort(
                (String) row[0],
                asLong(row[1]),
                asLong(row[2]),
                asLong(row[3]),
                asLong(row[4]),
                asLong(row[5]),
                asLong(row[6]),
                row[7] == null ? null : ((Number) row[7]).doubleValue());
    }

    private long asLong(Object value) {
        return ((Number) value).longValue();
    }
}
