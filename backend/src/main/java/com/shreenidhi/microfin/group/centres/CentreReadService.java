package com.shreenidhi.microfin.group.centres;

import com.shreenidhi.microfin.group.centres.domain.Centre;
import com.shreenidhi.microfin.group.centres.domain.CentreAgent;
import com.shreenidhi.microfin.group.centres.domain.CentreAgentRepository;
import com.shreenidhi.microfin.group.centres.domain.CentreMember;
import com.shreenidhi.microfin.group.centres.domain.CentreMemberRepository;
import com.shreenidhi.microfin.group.centres.domain.CentreRepository;
import com.shreenidhi.microfin.group.centres.domain.CentreStatus;
import com.shreenidhi.microfin.group.centres.domain.MeetingDay;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read-only centre lookup port exposed to downstream group-loan modules (T-43, T-44, T-53, T-26). */
@Service
@RequiredArgsConstructor
public class CentreReadService {

    private final CentreRepository centreRepository;
    private final CentreAgentRepository centreAgentRepository;
    private final CentreMemberRepository centreMemberRepository;

    @Transactional(readOnly = true)
    public Optional<Long> currentAgentId(Long centreId) {
        if (centreId == null) {
            return Optional.empty();
        }
        return centreAgentRepository.findByCentreIdAndEndDateIsNull(centreId)
            .map(CentreAgent::getAgentUserId);
    }

    @Transactional(readOnly = true)
    public List<Long> activeCentreIdsForAgent(Long agentUserId) {
        if (agentUserId == null) {
            return List.of();
        }
        return centreAgentRepository.findByAgentUserIdAndEndDateIsNull(agentUserId).stream()
            .map(CentreAgent::getCentreId)
            .toList();
    }

    @Transactional(readOnly = true)
    public Optional<Long> activeCentreIdForMember(Long memberId) {
        if (memberId == null) {
            return Optional.empty();
        }
        return centreMemberRepository.findByMemberIdAndLeftOnIsNull(memberId)
            .map(CentreMember::getCentreId);
    }

    @Transactional(readOnly = true)
    public boolean meetsMinMembers(Long centreId) {
        if (centreId == null) {
            return false;
        }
        Optional<Centre> centre = centreRepository.findById(centreId);
        if (centre.isEmpty()) {
            return false;
        }
        long activeCount = centreMemberRepository.countByCentreIdAndLeftOnIsNull(centreId);
        return activeCount >= centre.get().getMinMembers();
    }

    @Transactional(readOnly = true)
    public Optional<CentreSummary> summary(Long centreId) {
        if (centreId == null) {
            return Optional.empty();
        }
        return centreRepository.findById(centreId)
            .map(c -> new CentreSummary(c.getId(), c.getCentreNumber(), c.getName(),
                c.getBranchId(), c.getMeetingDay(), c.getStatus()));
    }

    @Transactional(readOnly = true)
    public Map<Long, CentreSummary> summariesOf(Collection<Long> centreIds) {
        if (centreIds == null || centreIds.isEmpty()) {
            return Map.of();
        }
        return centreRepository.findAllById(centreIds).stream()
            .collect(Collectors.toMap(
                Centre::getId,
                c -> new CentreSummary(c.getId(), c.getCentreNumber(), c.getName(),
                    c.getBranchId(), c.getMeetingDay(), c.getStatus()),
                (a, b) -> a));
    }

    /** Lightweight centre summary for downstream group modules. */
    public record CentreSummary(
        Long id,
        String centreNumber,
        String name,
        Long branchId,
        MeetingDay meetingDay,
        CentreStatus status
    ) {
    }
}
