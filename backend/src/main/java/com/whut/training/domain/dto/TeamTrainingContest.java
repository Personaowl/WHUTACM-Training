package com.whut.training.domain.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

public record TeamTrainingContest(long id, String contestId, String title, String contestUrl, String invitationUrl,
                                  Long startsAtSeconds, String note, boolean teamOnly) {
    public record Draft(
            @NotBlank(message = "请输入比赛名称") @Size(max = 120, message = "比赛名称最多 120 个字符") String title,
            @NotBlank(message = "请输入比赛链接") @Size(max = 320, message = "比赛链接过长") String contestUrl,
            @NotBlank(message = "请输入邀请链接") @Size(max = 320, message = "邀请链接过长") String invitationUrl,
            @Size(max = 16, message = "开赛时间格式不正确") String startsAt,
            @Size(max = 500, message = "备注最多 500 个字符") String note,
            @NotNull(message = "请选择可见范围") Boolean teamOnly
    ) {}

    public record Page(List<TeamTrainingContest> items, int page, int totalPages) {}
}
