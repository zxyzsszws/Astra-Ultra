package com.astra.core.config;

import com.astra.core.chat.mapper.ChatConversationMapper;
import com.astra.core.chat.mapper.ChatConversationMemberMapper;
import com.astra.core.chat.mapper.ChatMessageDedupeMapper;
import com.astra.core.chat.mapper.ChatMessageMapper;
import com.astra.core.chat.mapper.ChatMessageMentionMapper;
import com.astra.core.audit.mapper.AuditLogMapper;
import com.astra.core.identity.mapper.IamDepartmentMapper;
import com.astra.core.identity.mapper.IamUserMapper;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** astra-core 模块配置：Mapper 扫描与模块属性绑定。Mapper/Entity 仅限本模块使用（ArchUnit 固化）。 */
@Configuration
@EnableConfigurationProperties({JwtProperties.class, MessageProperties.class})
@MapperScan(basePackageClasses = {IamUserMapper.class, IamDepartmentMapper.class,
    ChatConversationMapper.class, ChatConversationMemberMapper.class, ChatMessageMapper.class,
    ChatMessageMentionMapper.class, ChatMessageDedupeMapper.class, AuditLogMapper.class})
public class CoreConfiguration {
}
