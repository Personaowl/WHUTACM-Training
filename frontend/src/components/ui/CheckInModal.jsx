import { useState } from "react";
import * as Dialog from "@radix-ui/react-dialog";
import * as VisuallyHidden from "@radix-ui/react-visually-hidden";

export default function CheckInModal({ open, onOpenChange, onCheckIn, loading, progress, result, title, makeup = false }) {
  const [submissionId, setSubmissionId] = useState("");
  const earnedScore = result?.earnedScore ?? result?.score ?? 0;

  function handleSubmit() {
    if (!submissionId.trim()) return;
    onCheckIn(Number(submissionId));
  }

  function handleClose() {
    setSubmissionId("");
    onOpenChange(false);
  }

  return (
    <Dialog.Root open={open} onOpenChange={handleClose}>
      <Dialog.Portal>
        <Dialog.Overlay className="fixed inset-0 bg-black/30 z-40" />
        <Dialog.Content className="fixed top-1/2 left-1/2 -translate-x-1/2 -translate-y-1/2 bg-bg-primary rounded-ui shadow-lg border border-border p-6 w-[400px] max-w-[90vw] z-50">
          <VisuallyHidden.Root>
            <Dialog.Title>{title || "提交打卡"}</Dialog.Title>
          </VisuallyHidden.Root>

          {!result ? (
            <div>
              <h3 className="text-base font-semibold text-text-primary m-0 mb-4">
                {title || "提交打卡"}
              </h3>
              <Dialog.Description className="mb-3 text-sm leading-6 text-text-secondary">
                {makeup ? "填写本人最近 500 条 CF 提交中，该题出题当日零点至今的 AC 编号。其他档位可另行补交，每天只计一次考勤，不加积分。" : "请填写本人最近 30 条 CF 提交中的 AC 编号。"}
              </Dialog.Description>
              <label htmlFor="daily-submission-id" className="block text-sm text-text-secondary mb-1.5">
                Codeforces 提交 ID
              </label>
              <input
                id="daily-submission-id"
                inputMode="numeric"
                className="w-full px-3 py-2 text-sm border border-border rounded-ui bg-bg-primary text-text-primary outline-hidden focus:border-ink-blue"
                value={submissionId}
                readOnly={loading}
                onChange={(e) => setSubmissionId(e.target.value)}
                placeholder="输入 submission ID"
                autoFocus
              />
              <div className="flex justify-end gap-2 mt-4">
                <button
                  className="px-3 py-1.5 text-nav border border-border rounded-ui bg-bg-primary text-text-primary hover:bg-bg-secondary"
                  onClick={handleClose}
                >
                  {loading ? "关闭" : "取消"}
                </button>
                <button
                  className="px-3 py-1.5 text-nav rounded-ui bg-action text-white hover:bg-action-hover disabled:opacity-50"
                  onClick={handleSubmit}
                  disabled={loading || !/^[1-9]\d*$/.test(submissionId.trim()) || !Number.isSafeInteger(Number(submissionId))}
                >
                  {loading ? "处理中…" : "提交校验"}
                </button>
              </div>
              <div role="status" aria-atomic="true" className="text-sm text-text-primary">
                {loading && <p className="m-0 mt-3">{progress || "正在校验提交记录"}</p>}
              </div>
              {loading && <p className="m-0 mt-1 text-xs leading-5 text-text-secondary">
                无需重复提交。关闭后，已排队的任务仍会继续，可稍后刷新查看记录。
              </p>}
            </div>
          ) : (
            <div className="text-center">
              <div
                className={`text-lg font-semibold mb-2 ${
                  result.accepted ? "text-success" : "text-error"
                }`}
              >
                {result.accepted ? makeup ? "补交成功 · 不加积分" : "校验通过" : "校验未通过"}
              </div>
              <Dialog.Description className="text-sm text-text-secondary m-0">
                Submission ID: {result.submissionId ?? "-"}
              </Dialog.Description>
              <p className="text-sm text-text-secondary m-0">
                Verdict: {result.verdict ?? "-"}
              </p>
              {result.accepted && earnedScore > 0 && (
                <p className="text-sm font-medium text-success m-0 mt-1">
                  +{earnedScore} 分
                </p>
              )}
              <button
                className="mt-4 px-4 py-1.5 text-nav rounded-ui bg-action text-white hover:bg-action-hover"
                onClick={handleClose}
              >
                确定
              </button>
            </div>
          )}
        </Dialog.Content>
      </Dialog.Portal>
    </Dialog.Root>
  );
}
