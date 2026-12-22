package com.jobstar.auth.model.entity;

import com.jobstar.common.event.OutboxEvent;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

@Entity
@Table(name = "outbox")
public class AuthOutboxEvent extends OutboxEvent {
}
