import { useState } from "react";
import { Flag } from "lucide-react";
import TeamTrainingContests from "../components/training/TeamTrainingContests";
import PageHeading from "../components/ui/PageHeading";

export default function TeamTrainingPage() {
  const [page, setPage] = useState(1);
  return <div className="stack-y-4">
    <header>
      <PageHeading icon={Flag} title="队内训练赛" />
      <p className="mt-2 mb-0 text-sm text-text-secondary">在 Codeforces 参赛，赛后在这里查看本站成绩和下载题解。原榜单遵循 Codeforces 的查看权限。</p>
    </header>
    <TeamTrainingContests page={page} onPageChange={setPage} />
  </div>;
}
