package com.astra.agent.run;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

@TableName("agent_trace_event")
public class AgentTraceEventEntity {
  @TableId(type = IdType.AUTO)
  private Long id;
  @TableField("run_id")
  private Long runId;
  @TableField("seq")
  private Integer seq;
  @TableField("trace_type")
  private String traceType;
  @TableField("payload")
  private String payload;
  @TableField("created_at")
  private LocalDateTime createdAt;

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public Long getRunId() { return runId; }
  public void setRunId(Long runId) { this.runId = runId; }
  public Integer getSeq() { return seq; }
  public void setSeq(Integer seq) { this.seq = seq; }
  public String getTraceType() { return traceType; }
  public void setTraceType(String traceType) { this.traceType = traceType; }
  public String getPayload() { return payload; }
  public void setPayload(String payload) { this.payload = payload; }
  public LocalDateTime getCreatedAt() { return createdAt; }
  public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
