package com.triagedeck.learn.domain;

/** 站点使用者的自述身份（真正的身份与角色仍来自 Keycloak JWT）。 */
public enum LearnerRole {
    PARENT,
    TEACHER,
    STUDENT
}
