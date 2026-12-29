package org.sanyuankexie.attendance.mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.sanyuankexie.attendance.common.DTO.RankDTO;
import org.sanyuankexie.attendance.model.AttendanceRank;
import org.sanyuankexie.attendance.model.RankExport;
import org.sanyuankexie.attendance.model.TermRankExport;

import java.util.List;

@Mapper
public interface AttendanceRankMapper {

    @Insert("""
            INSERT INTO attendance_rank (user_id, week, total_time, term)
            VALUES (#{userId}, #{week}, #{totalTime}, #{term})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    void insert(AttendanceRank rank);

    @Update("""
            UPDATE attendance_rank
            SET total_time = #{totalTime}
            WHERE id = #{id}
            """)
    void updateById(AttendanceRank rank);

    @Select("""
            SELECT * FROM attendance_rank
            WHERE user_id = #{userId} AND week = #{week} AND term = #{term}
            """)
    AttendanceRank selectByUserIdAndWeek(
            @Param("userId") Long userId,
            @Param("week") int week,
            @Param("term") String term
    );

    @Select("""
            SELECT * FROM attendance_rank
            WHERE user_id = #{userId} AND week = #{week} AND term = #{term}
            FOR UPDATE
            """)
    AttendanceRank lockByUserIdAndWeek(
            @Param("userId") Long userId,
            @Param("week") int week,
            @Param("term") String term
    );

    @Select("""
            SELECT r.user_id, r.total_time, r.week,
                   u.name AS user_name, u.dept AS user_dept, u.location AS user_location
            FROM attendance_rank r
            LEFT JOIN `user` u ON u.id = r.user_id
            WHERE r.week = #{week} AND r.term = #{term} AND u.grade IN (#{grade}, #{grade} + 2000)
            ORDER BY r.total_time DESC, r.user_id ASC
            LIMIT 10
            """)
    List<RankDTO> getTopFive(
            @Param("week") int week,
            @Param("term") String term,
            @Param("grade") int grade
    );

    @Select("""
            SELECT r.user_id, r.total_time, r.week,
                   u.name AS user_name, u.dept AS user_dept, u.location AS user_location
            FROM attendance_rank r
            LEFT JOIN `user` u ON u.id = r.user_id
            WHERE r.week = #{week} AND r.term = #{term} AND (u.grade BETWEEN 0 AND #{grade} - 1 OR u.grade BETWEEN 2000 AND 1999 + #{grade})
            ORDER BY r.total_time DESC, r.user_id ASC
            LIMIT 10
            """)
    List<RankDTO> getTopOldFive(
            @Param("week") int week,
            @Param("term") String term,
            @Param("grade") int grade
    );

    @Select("""
            SELECT r.user_id, r.total_time, r.week,
                   u.name AS user_name, u.dept AS user_dept, u.location AS user_location
            FROM attendance_rank r
            LEFT JOIN `user` u ON u.id = r.user_id
            WHERE r.week = #{week} AND r.term = #{term}
            ORDER BY r.total_time DESC, r.user_id ASC
            """)
    List<RankDTO> getAll(@Param("week") int week, @Param("term") String term);

    @Select("""
            SELECT r.user_id, r.total_time, r.week,
                   u.name AS user_name, u.dept AS user_dept, u.location AS user_location,
                   CASE
                       WHEN u.grade IN (#{grade}, #{grade} + 2000) THEN FALSE
                       WHEN (u.grade BETWEEN 0 AND #{grade} - 1 OR u.grade BETWEEN 2000 AND 1999 + #{grade}) THEN TRUE
                   END AS senior
            FROM attendance_rank r
            INNER JOIN `user` u ON u.id = r.user_id
            WHERE r.week = #{week} AND r.term = #{term} AND r.total_time > 0
            ORDER BY r.total_time DESC, r.user_id ASC
            """)
    List<RankDTO> getFullRank(
            @Param("week") int week,
            @Param("term") String term,
            @Param("grade") int grade
    );

    @Insert("""
            INSERT INTO attendance_rank (user_id, week, total_time, term)
            VALUES (#{userId}, #{week}, #{delta}, #{term})
            ON DUPLICATE KEY UPDATE total_time = total_time + #{delta}
            """)
    int upsertAdd(
            @Param("userId") Long userId,
            @Param("week") Integer week,
            @Param("delta") Long delta,
            @Param("term") String term
    );

    @Update("""
            UPDATE attendance_rank
            SET total_time = total_time + #{time}
            WHERE user_id = #{userId} AND week = #{week} AND term = #{term}
            """)
    int add(
            @Param("userId") Long userId,
            @Param("week") Integer week,
            @Param("term") String term,
            @Param("time") Long time
    );

    @Update("""
            UPDATE attendance_rank
            SET total_time = CASE WHEN total_time > #{time} THEN total_time - #{time} ELSE 0 END
            WHERE user_id = #{userId} AND week = #{week} AND term = #{term}
            """)
    int sub(
            @Param("userId") Long userId,
            @Param("week") Integer week,
            @Param("term") String term,
            @Param("time") Long time
    );

    @Update("""
            UPDATE attendance_rank
            SET total_time = #{time}
            WHERE user_id = #{userId} AND week = #{week} AND term = #{term}
            """)
    int set(
            @Param("userId") Long userId,
            @Param("week") Integer week,
            @Param("term") String term,
            @Param("time") Long time
    );

    @Select("""
            SELECT u.id, u.name, u.dept,
                   ROUND(COALESCE(r.total_time, 0) / 1000.0 / 60.0 / 60.0, 2) AS total_time,
                   #{week} AS week
            FROM `user` AS u
            LEFT JOIN attendance_rank AS r
                   ON r.user_id = u.id AND r.week = #{week} AND r.term = #{term}
            WHERE u.grade IN (#{grade}, #{grade} + 2000)
              AND (#{dept} IS NULL OR u.dept = #{dept})
            ORDER BY COALESCE(r.total_time, 0) DESC, u.id ASC
            """)
    List<RankExport> getNewWeekRank(
            @Param("term") String term,
            @Param("dept") String dept,
            @Param("week") int week,
            @Param("grade") int grade
    );

    @Select("""
            SELECT u.id, u.name, u.dept,
                   ROUND(COALESCE(SUM(r.total_time), 0) / 1000.0 / 60.0 / 60.0, 2) AS total_time,
                   COUNT(DISTINCT r.week) AS total_weeks,
                   CASE WHEN COUNT(DISTINCT r.week) = 0 THEN 0
                        ELSE ROUND(SUM(r.total_time) * 1.0 / COUNT(DISTINCT r.week) / 1000.0 / 60.0 / 60.0, 2)
                   END AS avg_time_per_week,
                   ROUND(COALESCE(MAX(r.total_time), 0) / 1000.0 / 60.0 / 60.0, 2) AS max_time_per_week,
                   ROUND(COALESCE(MIN(r.total_time), 0) / 1000.0 / 60.0 / 60.0, 2) AS min_time_per_week
            FROM `user` AS u
            LEFT JOIN attendance_rank AS r
                   ON r.user_id = u.id
                  AND r.term = #{term}
                  AND r.week BETWEEN #{startWeek} AND #{endWeek}
            WHERE u.grade IN (#{grade}, #{grade} + 2000)
              AND (#{dept} IS NULL OR u.dept = #{dept})
            GROUP BY u.id, u.name, u.dept
            ORDER BY COALESCE(SUM(r.total_time), 0) DESC, u.id ASC
            """)
    List<TermRankExport> getTermRankWithWeeklyStats(
            @Param("term") String term,
            @Param("dept") String dept,
            @Param("grade") int grade,
            @Param("startWeek") int startWeek,
            @Param("endWeek") int endWeek
    );

    @Select("""
            SELECT u.id, u.name, u.dept,
                   ROUND(COALESCE(r.total_time, 0) / 1000.0 / 60.0 / 60.0, 2) AS total_time,
                   #{week} AS week
            FROM `user` AS u
            LEFT JOIN attendance_rank AS r
                   ON r.user_id = u.id AND r.week = #{week} AND r.term = #{term}
            WHERE (u.grade BETWEEN 0 AND #{grade} - 1 OR u.grade BETWEEN 2000 AND 1999 + #{grade})
              AND (#{dept} IS NULL OR u.dept = #{dept})
            ORDER BY COALESCE(r.total_time, 0) DESC, u.id ASC
            """)
    List<RankExport> getOldWeekRank(
            @Param("term") String term,
            @Param("dept") String dept,
            @Param("week") int week,
            @Param("grade") int grade
    );

    @Select("""
            SELECT u.id, u.name, u.dept,
                   ROUND(COALESCE(SUM(r.total_time), 0) / 1000.0 / 60.0 / 60.0, 2) AS total_time
            FROM `user` AS u
            LEFT JOIN attendance_rank AS r
                   ON r.user_id = u.id AND r.term = #{term}
            WHERE u.grade IN (#{grade}, #{grade} + 2000)
            GROUP BY u.id, u.name, u.dept
            ORDER BY COALESCE(SUM(r.total_time), 0) DESC, u.id ASC
            """)
    List<RankExport> getAllNewWeekRanMine(
            @Param("term") String term,
            @Param("grade") int grade
    );
}
