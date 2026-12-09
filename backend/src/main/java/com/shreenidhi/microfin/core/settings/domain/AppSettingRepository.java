package com.shreenidhi.microfin.core.settings.domain;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** Repository for {@link AppSetting}. */
public interface AppSettingRepository extends JpaRepository<AppSetting, Long> {

    List<AppSetting> findAllByOrderBySettingKeyAsc();

    Optional<AppSetting> findBySettingKey(String settingKey);
}
