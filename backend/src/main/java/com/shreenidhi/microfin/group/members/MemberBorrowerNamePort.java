package com.shreenidhi.microfin.group.members;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.group.members.domain.Member;
import com.shreenidhi.microfin.group.members.domain.MemberRepository;
import com.shreenidhi.microfin.ledger.posting.BorrowerNamePort.BorrowerSummary;
import com.shreenidhi.microfin.ledger.posting.BorrowerNameSource;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Resolves group member display names and summaries for ledger, receipts, and reports. */
@Component
@RequiredArgsConstructor
public class MemberBorrowerNamePort implements BorrowerNameSource {

    private static final int SEARCH_LIMIT = 500;

    private final MemberRepository memberRepository;

    @Override
    public LoanType supports() {
        return LoanType.GROUP;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<String> nameOf(Long borrowerId) {
        if (borrowerId == null) {
            return Optional.empty();
        }
        return memberRepository.findById(borrowerId).map(Member::displayName);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, String> namesOf(Collection<Long> borrowerIds) {
        if (borrowerIds == null || borrowerIds.isEmpty()) {
            return Collections.emptyMap();
        }
        return memberRepository.findAllByIdIn(borrowerIds).stream()
            .collect(Collectors.toMap(Member::getId, Member::displayName, (a, b) -> a));
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, BorrowerSummary> detailsOf(Collection<Long> borrowerIds) {
        if (borrowerIds == null || borrowerIds.isEmpty()) {
            return Map.of();
        }
        return memberRepository.findAllByIdIn(borrowerIds).stream()
            .collect(Collectors.toMap(
                Member::getId,
                m -> new BorrowerSummary(m.getId(), m.getMemberNumber(), m.displayName(), m.getPhone()),
                (a, b) -> a));
    }

    @Override
    @Transactional(readOnly = true)
    public Set<Long> matchingIds(String q) {
        if (q == null) {
            return Set.of();
        }
        String trimmed = q.trim();
        if (trimmed.isEmpty()) {
            return Set.of();
        }
        boolean digitsOnly = trimmed.chars().allMatch(Character::isDigit);
        String escaped = escapeLike(trimmed);
        PageRequest limit = PageRequest.of(0, SEARCH_LIMIT);
        List<Long> ids;
        if (digitsOnly) {
            if (trimmed.length() < 3) {
                return Set.of();
            }
            ids = memberRepository.findIdsByDigitsQuery(escaped + "%", limit);
        } else {
            ids = memberRepository.findIdsByTextQuery(
                "%" + escaped.toLowerCase(Locale.ROOT) + "%",
                escaped.toLowerCase(Locale.ROOT) + "%",
                limit);
        }
        return ids.isEmpty() ? Set.of() : new LinkedHashSet<>(ids);
    }

    private static String escapeLike(String raw) {
        return raw.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }
}
