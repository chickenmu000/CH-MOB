package com.ch.mob;

import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;

import java.lang.reflect.Method;
import java.util.Map;

/**
 * ModelEngine 연동 (리플렉션 - ModelEngine 버전이 달라도 안 깨지게).
 * 모델이 붙은 몹이면 "모델의 키" 를 알려줘요. 이름표는 그 위에 떠요.
 *   ModelEngineAPI.getModeledEntity(entity) -> getModels() -> ActiveModel
 *   ActiveModel.getBlueprint().getMainHitbox().getHeight() × 모델 크기
 */
public final class ModelEngineHook {

    private boolean available;
    private Method getModeledEntity;

    public void init() {
        available = false;
        if (Bukkit.getPluginManager().getPlugin("ModelEngine") == null) return;
        try {
            Class<?> api = Class.forName("com.ticxo.modelengine.api.ModelEngineAPI");
            getModeledEntity = api.getMethod("getModeledEntity", Entity.class);
            available = true;
        } catch (ReflectiveOperationException | LinkageError e) {
            try {
                Class<?> api = Class.forName("com.ticxo.modelengine.api.ModelEngineAPI");
                getModeledEntity = api.getMethod("getModeledEntity", java.util.UUID.class);
                available = true;
            } catch (ReflectiveOperationException | LinkageError ignored) {
                available = false;
            }
        }
    }

    public boolean available() {
        return available;
    }

    /** 모델이 있으면 모델 키(블록), 없으면 -1. */
    public double modelHeight(Entity entity) {
        if (!available) return -1;
        try {
            Object modeled = getModeledEntity.getParameterTypes()[0] == Entity.class
                    ? getModeledEntity.invoke(null, entity)
                    : getModeledEntity.invoke(null, entity.getUniqueId());
            if (modeled == null) return -1;
            Object models = modeled.getClass().getMethod("getModels").invoke(modeled);
            if (!(models instanceof Map<?, ?> map) || map.isEmpty()) return -1;
            double best = -1;
            for (Object active : map.values()) {
                double h = hitboxHeight(active) * scale(active);
                if (h > best) best = h;
            }
            return best;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return -1;
        }
    }

    private static double hitboxHeight(Object activeModel) throws ReflectiveOperationException {
        Object blueprint = activeModel.getClass().getMethod("getBlueprint").invoke(activeModel);
        Object hitbox = blueprint.getClass().getMethod("getMainHitbox").invoke(blueprint);
        Object h = hitbox.getClass().getMethod("getHeight").invoke(hitbox);
        return ((Number) h).doubleValue();
    }

    private static double scale(Object activeModel) {
        for (String name : new String[]{"getScale", "getModelScale", "getHitboxScale"}) {
            try {
                Object v = activeModel.getClass().getMethod(name).invoke(activeModel);
                if (v instanceof Number n && n.doubleValue() > 0) return n.doubleValue();
            } catch (ReflectiveOperationException | RuntimeException ignored) {
            }
        }
        return 1;
    }
}
