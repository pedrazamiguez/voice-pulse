package com.voicepulse.loadgen.domain.ports.inbound;

import com.voicepulse.loadgen.domain.model.LoadTestConfig;

/** Driving port for resolving and validating a complete load-test execution plan. */
public interface BuildLoadPlanUseCase {

    /** Resolves the active profile and overrides into a validated {@link LoadTestConfig}. */
    LoadTestConfig buildLoadPlan();
}
