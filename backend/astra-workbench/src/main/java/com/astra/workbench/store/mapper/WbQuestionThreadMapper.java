package com.astra.workbench.store.mapper;

import com.astra.workbench.store.entity.WbQuestionThread;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface WbQuestionThreadMapper extends BaseMapper<WbQuestionThread> {
    /** Replay path: current read for the committed status without taking a write lock. */
    @Select("SELECT * FROM wb_question_thread WHERE id = #{id} FOR SHARE")
    WbQuestionThread selectByIdForShare(@Param("id") long id);
}
