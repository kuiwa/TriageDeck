package com.triagedeck.site.service;

import java.time.LocalDate;
import java.time.ZoneId;

import com.triagedeck.site.api.SiteVisitView;
import com.triagedeck.site.repo.SiteVisitRepository;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SiteVisitService {

    private final SiteVisitRepository repository;
    private final ZoneId businessZone;

    public SiteVisitService(
            SiteVisitRepository repository,
            @Value("${app.business-zone:Asia/Shanghai}") String businessZone) {
        this.repository = repository;
        this.businessZone = ZoneId.of(businessZone);
    }

    /** 记录一次访问；返回当天与累计计数。 */
    @Transactional
    public SiteVisitView record() {
        LocalDate today = LocalDate.now(businessZone);
        return new SiteVisitView(repository.increment(today), repository.total());
    }

    /** 只读查询，不增加计数。 */
    @Transactional(readOnly = true)
    public SiteVisitView current() {
        LocalDate today = LocalDate.now(businessZone);
        return new SiteVisitView(repository.find(today), repository.total());
    }
}
