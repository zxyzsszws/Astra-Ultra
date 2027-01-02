package com.astra.workbench.store.mapper;

import com.astra.workbench.store.entity.WbQuestionReply;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface WbQuestionReplyMapper extends BaseMapper<WbQuestionReply> {
    /** Replay path: current read so a committed binding is visible past an older RR snapshot. */
    @Select("SELECT * FROM wb_question_reply WHERE message_id = #{messageId} FOR SHARE")
    WbQuestionReply selectByMessageIdForShare(@Param("messageId") long messageId);
}
