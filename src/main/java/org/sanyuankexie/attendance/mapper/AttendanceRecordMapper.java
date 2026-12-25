package org.sanyuankexie.attendance.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.ResultMap;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.sanyuankexie.attendance.common.DTO.RecordDTO;
import org.sanyuankexie.attendance.model.AttendanceRecord;

import java.util.List;

import static com.baomidou.mybatisplus.core.toolkit.Constants.MYBATIS_PLUS;
import static com.baomidou.mybatisplus.core.toolkit.StringPool.UNDERSCORE;

@Mapper
public interface AttendanceRecordMapper extends BaseMapper<RecordDTO> {

    @Insert("""
            INSERT INTO attendance_record
            (id, user_id, `start`, `end`, status, operator_id, term, accumulated_time)
            VALUES (#{id}, #{userId}, #{start}, #{end}, #{status}, #{operatorId}, #{term}, #{accumulatedTime})
            """)
    void insert(AttendanceRecord record);

    @Select("""
            SELECT * FROM attendance_record
            WHERE id = #{id}
            """)
    AttendanceRecord selectRecordById(@Param("id") String id);

    @Select("""
            SELECT * FROM attendance_record
            WHERE user_id = #{userId} AND status = #{status} AND term = #{term}
            """)
    AttendanceRecord selectByUserIdAndStatus(@Param("userId") Long userId, @Param("status") int status, @Param("term") String term);

    @Update("""
            UPDATE attendance_record
            SET `end` = #{end}, status = #{status}, operator_id = #{operatorId}
            WHERE id = #{id} AND status = 1
            """)
    int updateOnlineRecordById(AttendanceRecord record);

    @Update("""
            UPDATE attendance_record
            SET `end` = #{end}, status = #{status}, operator_id = #{operatorId}
            WHERE id = #{id}
            """)
    void updateById(AttendanceRecord record);

    @ResultMap(MYBATIS_PLUS + UNDERSCORE + "RecordDTO")
    @Select("""
            SELECT r.user_id AS user_id, u.name AS user_name, u.dept AS user_dept, u.location AS user_location
            FROM attendance_record r
            LEFT JOIN `user` u ON u.id = r.user_id
            WHERE r.status = 1 AND r.term = #{term}
            ORDER BY r.user_id ASC
            """)
    List<RecordDTO> selectOnlineRecord(@Param("term") String term);

    @ResultMap(MYBATIS_PLUS + UNDERSCORE + "RecordDTO")
    @Select("""
            SELECT r.id AS id, r.user_id AS user_id, r.`start` AS `start`, r.`end` AS `end`, r.status AS status,
                   u.name AS user_name, u.dept AS user_dept, u.location AS user_location,
                   r.accumulated_time AS accumulated_time,
                   (r.term = #{currentTerm} AND r.status = -1 AND a.sign_record_id IS NULL) AS can_appeal
            FROM attendance_record r
            LEFT JOIN `user` u ON u.id = r.user_id
            LEFT JOIN (
                SELECT DISTINCT sign_record_id FROM appeal_record
                WHERE appeal_user_id = #{userId} AND status IN (0, 1)
            ) a ON a.sign_record_id = r.id
            WHERE r.user_id = #{userId} AND r.term = #{term}
            ORDER BY r.`start` DESC, r.id DESC
            """)
    List<RecordDTO> selectRecordListByUserId(
            @Param("userId") Long userId,
            @Param("term") String term,
            @Param("currentTerm") String currentTerm
    );

    @Select("""
            SELECT term
            FROM (SELECT term FROM attendance_record WHERE user_id = #{userId} GROUP BY term) AS art
            ORDER BY term DESC
            """)
    List<String> selectTerm(@Param("userId") Long userId);
}
