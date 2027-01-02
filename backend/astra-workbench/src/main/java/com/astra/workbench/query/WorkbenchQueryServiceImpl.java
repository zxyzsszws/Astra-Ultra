package com.astra.workbench.query;

import com.astra.common.security.CurrentUser;
import com.astra.workbench.api.WorkbenchQueryService;
import java.util.List;
import org.springframework.stereotype.Service;

/** Production WorkbenchQueryService backed by wb_* read model and core visibility APIs. */
@Service
public class WorkbenchQueryServiceImpl implements WorkbenchQueryService {
    private final WorkbenchReadModel readModel;

    public WorkbenchQueryServiceImpl(WorkbenchReadModel readModel) {
        this.readModel = readModel;
    }

    @Override
    public Event analyzeEvent(CurrentUser actor, long eventId) {
        return readModel.analyzeEvent(actor, eventId);
    }

    @Override
    public Question requireQuestion(CurrentUser actor, long questionId) {
        return readModel.requireQuestion(actor, questionId);
    }

    @Override
    public Page queryWorkbench(CurrentUser actor, Criteria criteria) {
        return readModel.queryWorkbench(actor, criteria);
    }

    @Override
    public List<EventOverview> eventOverviews(CurrentUser actor, List<Long> eventIds) {
        return readModel.eventOverviews(actor, eventIds);
    }
}
