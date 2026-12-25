package org.sanyuankexie.attendance.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.sanyuankexie.attendance.model.User;

@Mapper
public interface UserInsertMapper extends BaseMapper<User> {
}
