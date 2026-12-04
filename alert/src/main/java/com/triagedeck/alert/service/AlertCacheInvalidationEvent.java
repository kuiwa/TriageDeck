package com.triagedeck.alert.service;

import java.util.UUID;

record AlertCacheInvalidationEvent(UUID alertId) {
}
