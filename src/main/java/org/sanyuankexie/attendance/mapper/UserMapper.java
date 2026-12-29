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
                <if test="dept != null">AND dept = #{dept}</if>
            </where>
            </script>
            """)
    List<User> selectList(@Param("grade") String grade, @Param("dept") String dept);

    @Select("""
            SELECT u.* FROM `user` u JOIN admin_account a ON a.user_id = u.id
            WHERE a.enabled = TRUE AND a.role = 3 AND a.dept = #{dept}
            """)
    List<User> selectDepartmentManagers(@Param("dept") String dept);

    @Select("""
            SELECT u.* FROM `user` u JOIN admin_account a ON a.user_id = u.id
            WHERE a.enabled = TRUE AND a.role = 2
            """)
    List<User> selectPresidium();

    @Select("""
            SELECT u.* FROM `user` u JOIN admin_account a ON a.user_id = u.id
            WHERE u.id = #{id} AND a.enabled = TRUE AND a.role IN (1, 2)
            """)
    User selectWeeklyReportRecipient(@Param("id") Long id);

    @Select("""
            SELECT EXISTS(SELECT 1 FROM attendance_record WHERE user_id = #{id})
                OR EXISTS(SELECT 1 FROM attendance_rank WHERE user_id = #{id})
                OR EXISTS(SELECT 1 FROM appeal_record WHERE appeal_user_id = #{id})
            """)
    boolean hasMemberHistory(@Param("id") Long id);

    @Select("SELECT id, name FROM `user` WHERE id = #{id}")
    User selectOperator(@Param("id") Long id);

    @Select("""
            <script>
            SELECT id, dept FROM `user` WHERE id IN
            <foreach item="id" collection="idList" open="(" separator="," close=")">
                #{id}
            </foreach>
            ORDER BY id FOR UPDATE
            </script>
            """)
    List<User> lockMembers(@Param("idList") List<Long> idList);

    @Select("""
            <script>
            SELECT COUNT(*) FROM admin_account WHERE user_id IN
            <foreach item="id" collection="idList" open="(" separator="," close=")">
                #{id}
            </foreach>
            </script>
            """)
    int countAdminAccounts(@Param("idList") List<Long> idList);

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
