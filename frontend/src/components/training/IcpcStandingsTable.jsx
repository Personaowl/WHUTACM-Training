import { useState } from "react";
import Pagination from "../ui/Pagination";
import { icpcCellView } from "./icpcStandings";

const PAGE_SIZE = 20;
const SUMMARY_COLUMNS = ["原排名", "本站成员", "通过", "罚时（分）"];

function ProblemCell({ points, result }) {
  const cell = icpcCellView(points, result);
  return <td className="icpc-problem-cell">
    <span className="icpc-cell" data-state={cell.state} title={cell.label}>
      <span className="sr-only">{cell.label}</span>
      <strong aria-hidden="true">{cell.mark}</strong>
      {cell.time && <small aria-hidden="true">{cell.time}</small>}
    </span>
  </td>;
}

export default function IcpcStandingsTable({ standings, memberNames }) {
  const [page, setPage] = useState(1);
  const totalPages = Math.max(1, Math.ceil(standings.rows.length / PAGE_SIZE));
  const currentPage = Math.min(page, totalPages);
  const rows = standings.rows.slice((currentPage - 1) * PAGE_SIZE, currentPage * PAGE_SIZE);
  return <>
    <div className="icpc-legend">
      <span><b data-state="solved">+</b>通过（+n 表示 n 次错误）</span>
      <span><b data-state="attempted">−n</b>未通过（n 次错误）</span>
      <span><b>—</b>未尝试</span>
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
            {row.problemPoints.map((points, i) => <ProblemCell key={i} points={points} result={row.problemResults[i]} />)}
          </tr>)}
        </tbody>
      </table>
    </div>
    <p className="icpc-source-note">只显示匹配到本站账号的记录，名次和罚时以 CF 原榜单为准。</p>
    <Pagination page={currentPage} totalPages={totalPages} onPageChange={setPage} />
  </>;
}
