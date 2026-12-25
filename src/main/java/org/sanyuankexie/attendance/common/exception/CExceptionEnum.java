package org.sanyuankexie.attendance.common.exception;

public enum CExceptionEnum {
    UNKNOWN(-1, "Unknown exception"),
    LOGIN_FAILED(-100, "验证失败"),
    USER_NO_EXIST(-200, "用户名不存在"),
    USER_ONLINE(-201, "不许重复签到"),
    USER_OFFLINE(-202, "宁没有签到噢"),
    USER_ID_NO_EXIST(-203, "学号不存在"),
    USER_C_OFFLINE(-204, "宁想举报的人不在线"),
    FREQUENT_OPERATION(-205, "宁操作太频繁了,请稍后重试"),
    No_ALLOW_TIME(-206, "该时段不允许签到"),
    PASSWORD_INCORRECT(-207, "密码错误"),
    DATE_ERR(-208, "周序不合理"),
    WEEK_NO_END(-209, "本周未结束"),
    TERM_NO_START(-210, "本学期未开始"),
    USER_LEAVE(-211, "宁已离开科协,请联系管理员"),
    SERVER_INTERNAL_ERROR(-212, "服务器内部错误"),
    INVALID_PARAM(-400, "参数不合法"),
    UNAUTHORIZED(-401, "未登录或登录已过期"),
    FORBIDDEN(-403, "权限不足"),
    APPEAL_ALREADY_DEALT(-409, "该申诉已处理，请勿重复操作");

    private Integer code;
    private String msg;

    CExceptionEnum(Integer code, String msg) {
        this.code = code;
        this.msg = msg;
    }

    public Integer getCode() {
        return code;
    }

    public void setCode(Integer code) {
        this.code = code;
    }

    public String getMsg() {
        return msg;
    }

    public void setMsg(String msg) {
        this.msg = msg;
    }
}
