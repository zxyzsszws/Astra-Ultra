package com.astra.workbench;

import org.springframework.boot.autoconfigure.SpringBootApplication;

/** Test-only assembly for workbench MySQL tests; production assembly stays in astra-app. */
@SpringBootApplication(scanBasePackages = {"com.astra.core", "com.astra.workbench"})
public class WorkbenchTestApplication {
}
