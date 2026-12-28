-- V31__audit_invest_actions.sql
-- 投资助手管理员操作审计（ADR-0143）：扩展 audit_event 的动作与目标类型约束。
alter table audit_event drop constraint ck_audit_event_action;
alter table audit_event add constraint ck_audit_event_action check (action in (
    'LOGIN','LOGOUT','LOGIN_FAILED','ALERT_CLEARED','ACCESS_DENIED',
    'RETAIL_MASTER_CHANGED','RETAIL_MAPPING_CHANGED','RETAIL_ORDER_APPROVED','RETAIL_ORDER_CANCELLED',
    'RETAIL_INVENTORY_INBOUND','RETAIL_INVENTORY_ADJUSTED','RETAIL_OUTBOUND_ADVANCED',
    'RETAIL_DELIVERY_ADVANCED','RETAIL_SIMULATION','RETAIL_ERP_SYNC',
    'INVEST_USER_CREATED','INVEST_USER_DISABLED','INVEST_USER_PASSWORD_RESET'
));

alter table audit_event drop constraint ck_audit_event_target_type;
alter table audit_event add constraint ck_audit_event_target_type check (target_type in (
    'ALERT','AUTH','ENDPOINT',
    'RETAIL_MASTER','RETAIL_MAPPING','RETAIL_ORDER','RETAIL_INVENTORY',
    'RETAIL_OUTBOUND','RETAIL_DELIVERY','RETAIL_ERP',
    'INVEST_USER'
));
