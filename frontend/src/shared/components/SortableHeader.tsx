import React from "react";

interface SortableHeaderProps {
  label: string;
  ariaSort: "ascending" | "descending" | "none";
  onSort: () => void;
}

/** 可排序列头：整格是一个按钮，键盘可达，箭头仅作视觉提示。 */
export function SortableHeader({ label, ariaSort, onSort }: SortableHeaderProps) {
  return (
    <th scope="col" aria-sort={ariaSort}>
      <button type="button" className="sort-button" onClick={onSort}>
        <span>{label}</span>
        <span className="sort-indicator" aria-hidden="true">
          {ariaSort === "ascending" ? "▲" : ariaSort === "descending" ? "▼" : "↕"}
        </span>
      </button>
    </th>
  );
}
