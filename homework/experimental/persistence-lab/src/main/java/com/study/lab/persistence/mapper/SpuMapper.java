package com.study.lab.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.study.lab.persistence.entity.Spu;

/**
 * 继承 BaseMapper 即白得单表 CRUD（insert/selectById/updateById/deleteById/selectList/selectPage...），
 * 不用写任何 SQL。复杂查询才需要自己加方法 + XML/注解 SQL。
 */
public interface SpuMapper extends BaseMapper<Spu> {
}
