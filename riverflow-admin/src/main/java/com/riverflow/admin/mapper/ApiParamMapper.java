package com.riverflow.admin.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.riverflow.api.entity.ApiParam;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface ApiParamMapper extends BaseMapper<ApiParam> {

    @Select("SELECT * FROM wf_api_param WHERE api_id = #{apiId} AND owner_type = 'api' AND del_flag = 0 ORDER BY sort_no")
    List<ApiParam> selectByApiId(@Param("apiId") Long apiId);

    /**
     * 物理删除单行（绕过逻辑删除，避免旧参数行堆积）
     */
    @Delete("DELETE FROM wf_api_param WHERE id = #{id}")
    int physicalDeleteById(@Param("id") Long id);

    /**
     * 物理删除指定归属下的全部参数行
     */
    @Delete("DELETE FROM wf_api_param WHERE api_id = #{apiId} AND owner_type = #{ownerType}")
    int physicalDeleteByOwner(@Param("apiId") Long apiId, @Param("ownerType") String ownerType);

    /**
     * 物理清理逻辑删除残留行（历史删插保存积累的垃圾数据）
     */
    @Delete("DELETE FROM wf_api_param WHERE del_flag = 1")
    int physicalDeleteLogicalRemoved();
}
