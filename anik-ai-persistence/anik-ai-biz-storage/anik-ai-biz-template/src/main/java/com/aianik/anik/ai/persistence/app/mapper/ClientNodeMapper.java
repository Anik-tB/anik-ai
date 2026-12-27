package com.aianik.anik.ai.persistence.app.mapper;

import com.aianik.anik.ai.persistence.app.po.ClientNodePO;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface ClientNodeMapper extends BaseMapper<ClientNodePO> {

    /**
     * Insert client nodes in batches
     */
    int insertBatch(@Param("list") List<ClientNodePO> list);
}
