package org.sanyuankexie.attendance.common.exception;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class ServiceException extends RuntimeException {
    private Integer code;
    private String msg;

    public ServiceException(CExceptionEnum exceptionEnum) {
        super(exceptionEnum.getMsg());
        this.code = exceptionEnum.getCode();
        this.msg = exceptionEnum.getMsg();
    }

    public ServiceException(CExceptionEnum exceptionEnum, Long userId) {
        super("<" + userId + ">" + exceptionEnum.getMsg());
        this.code = exceptionEnum.getCode();
        this.msg = "<" + userId + ">" + exceptionEnum.getMsg();
    }

    public ServiceException(CExceptionEnum exceptionEnum, String msg) {
        super(msg);
        this.code = exceptionEnum.getCode();
        this.msg = msg;
    }
}
