package org.sanyuankexie.attendance.mapper;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.sanyuankexie.attendance.model.User;

import java.util.List;

@Mapper
public interface UserMapper {

    // Lock before the first consistent read so MySQL does not reuse a stale snapshot.
    @Select("SELECT * FROM `user` WHERE id = #{id} FOR UPDATE")
    User lockByUserId(@Param("id") Long id);

    @Select("""
            SELECT * FROM `user` WHERE id = #{id}
            """)
    User selectByUserId(@Param("id") Long id);

    @Select("""
            <script>
            SELECT * FROM `user`
            <where>
                <if test="grade != null and grade != ''">grade = #{grade}</if>
            </where>
            </script>
            """)
    List<User> selectList(@Param("grade") String grade);

    @Select("""
            SELECT * FROM `user` WHERE role = #{department}
            """)
    List<User> selectDepartmentManager(@Param("department") int department);

    @Select("""
            <script>
            SELECT COUNT(*) FROM attendance_record
            WHERE status = 1 AND term = #{term} AND user_id IN
            <foreach item="id" collection="idList" open="(" separator="," close=")">
                #{id}
            </foreach>
            </script>
            """)
    int countOnline(@Param("idList") List<Long> idList, @Param("term") String term);

    @Delete("""
            <script>
            DELETE FROM `user`
            WHERE id IN
            <foreach item="id" collection="idList" open="(" separator="," close=")">
                #{id}
            </foreach>
            </script>
            """)
    int delete(@Param("idList") List<Long> idList);
}
