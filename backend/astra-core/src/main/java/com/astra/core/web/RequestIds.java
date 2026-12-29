package com.astra.core.web;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.MDC;

/** requestId 提取：请求属性优先，MDC 兜底（与 app 的 RequestIdFilter 约定一致）。 */
public final class RequestIds {
  private RequestIds() {}

  public static String of(HttpServletRequest request) {
    String id = (String) request.getAttribute("requestId");
    if (id != null && !id.isBlank()) {
      return id;
    }
    String mdc = MDC.get("requestId");
    return mdc == null ? "" : mdc;
  }
}
