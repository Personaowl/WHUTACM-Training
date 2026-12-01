import { useState } from "react";
import Pagination from "../ui/Pagination";
import { icpcCellView } from "./icpcStandings";

const PAGE_SIZE = 20;
const SUMMARY_COLUMNS = ["原排名", "本站成员", "通过", "罚时（分）"];

function ProblemCell({ points, result, upsolvers }) {
  const cell = icpcCellView(points, result, upsolvers);
  return <td className="icpc-problem-cell">
    <span className="icpc-cell" data-state={cell.state} title={cell.label}>
      <span className="sr-only">{cell.label}</span>
      <strong aria-hidden="true">{cell.mark}</strong>
      {cell.time && <small aria-hidden="true">{cell.time}</small>}
    </span>
  </td>;
}

export default function IcpcStandingsTable({ standings, memberNames, practice }) {
  const [page, setPage] = useState(1);
  const totalPages = Math.max(1, Math.ceil(standings.rows.length / PAGE_SIZE));
  const currentPage = Math.min(page, totalPages);
  const rows = standings.rows.slice((currentPage - 1) * PAGE_SIZE, currentPage * PAGE_SIZE);
  const supplemental = practice?.solvedByHandle;
  const practiceNote = practice?.status === "PARTIAL" ? "补题仅覆盖已读取的近期提交，未标记不代表没有补题。"
    : practice?.status !== "COMPLETE" ? "暂未取得补题数据，未标记不代表没有补题。" : "";
  return <>
    <div className="icpc-legend">
      <span><b data-state="solved" aria-hidden="true">+</b>赛时通过（+n 表示 n 次错误）</span>
      <span><b data-state="attempted" aria-hidden="true">−n</b>尝试未过（n 次错误）</span>
      <span><b data-state="upsolved" aria-hidden="true">✓</b>赛后通过</span>
      <span><b aria-hidden="true">—</b>未尝试</span>
      <small className="icpc-scroll-hint">题目列可左右滚动</small>
    </div>
    <div tabIndex={0} role="region" aria-label="ICPC 训练赛榜单，可横向滚动" className="icpc-scroll">
      <table className="icpc-standings" style={{ "--icpc-problems": standings.problems.length }}>
        <thead><tr>
          {SUMMARY_COLUMNS.map(title => <th key={title} scope="col">{title}</th>)}
          {standings.problems.map((problem, index) => <th key={index} scope="col" title={problem.name}>{problem.index}</th>)}
        </tr></thead>
        <tbody>
          {rows.map((row, index) => <tr key={index}>
            <td>{row.rank ?? "—"}</td>
            <th scope="row" className="icpc-member">
              {row.handles.map(handle => <div key={handle}>
                <strong>{memberNames?.[handle] ?? handle}</strong>
                {memberNames?.[handle] && memberNames[handle] !== handle && <small>{handle}</small>}
              </div>)}
            </th>
            <td className="icpc-solved-count">{row.points}</td>
            <td>{row.penalty}</td>
            {row.problemPoints.map((points, i) => <ProblemCell key={i} points={points} result={row.problemResults[i]}
              upsolvers={row.handles.filter(handle => supplemental?.[handle.trim().toLowerCase()]?.includes(standings.problems[i].index))} />)}
          </tr>)}
        </tbody>
      </table>
    </div>
    <p className="icpc-source-note">名次、通过数和罚时保留 CF 赛时结果，补题单独标记。{practiceNote}</p>
    <Pagination page={currentPage} totalPages={totalPages} onPageChange={setPage} />
  </>;
}
