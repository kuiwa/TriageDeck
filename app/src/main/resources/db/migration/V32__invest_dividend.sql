-- V32__invest_dividend.sql
-- 投资助手持仓分红（ADR-0143 增量）：流水增加 DIVIDEND 方向。
alter table invest_trade drop constraint if exists invest_trade_side_check;
alter table invest_trade add constraint invest_trade_side_check
    check (side in ('BUY', 'SELL', 'ADJUST', 'DIVIDEND'));
