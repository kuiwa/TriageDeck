import { pagination as zhPagination } from "../zh/pagination";

type PaginationKey = keyof typeof zhPagination;

export const pagination: { [K in PaginationKey]: string } = {
  "pagination.previous": "Previous",
  "pagination.next": "Next",
  "pagination.pageLabel": "Page {page}",
};
