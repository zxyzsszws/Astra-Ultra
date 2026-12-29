package com.astra.core.chat.mapper;

import com.astra.core.chat.entity.ChatMessageMention;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface ChatMessageMentionMapper extends BaseMapper<ChatMessageMention> {
}
