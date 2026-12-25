package com.whut.training.domain.dto;

import jakarta.validation.constraints.Size;

public record AdminSchoolProfile(
        @Size(max = 100, message = "姓名不能超过 100 个字符") String realName,
        @Size(max = 150, message = "学院不能超过 150 个字符") String college,
        @Size(max = 150, message = "班级不能超过 150 个字符") String className
) {}
