package com.ruoyi.common.core.redis;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.BoundSetOperations;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.stereotype.Component;

/**
 * 缓存工具类。
 *
 * <p>默认使用进程内内存缓存（{@code openlims.cache.mode=memory}），因此 OpenLIMS 本地开发/单机部署
 * 不依赖 Redis 即可登录、获取验证码、缓存字典与令牌；将 {@code openlims.cache.mode} 设为
 * {@code redis} 时切回若依默认的 Redis 实现（多实例部署需要 Redis，保证登录态共享）。</p>
 *
 * @author ruoyi
 **/
@SuppressWarnings(value = { "unchecked", "rawtypes" })
@Component
public class RedisCache
{
    @Autowired(required = false)
    public RedisTemplate redisTemplate;

    @Value("${openlims.cache.mode:memory}")
    private String cacheMode = "memory";

    private final ConcurrentHashMap<String, CacheEntry> memory = new ConcurrentHashMap<>();

    private boolean useRedis()
    {
        return "redis".equalsIgnoreCase(cacheMode) && redisTemplate != null;
    }

    /** 当前是否真正使用 Redis；缓存监控页据此判断能否读取 Redis INFO。 */
    public boolean isRedisMode()
    {
        return useRedis();
    }

    /**
     * 缓存基本的对象，Integer、String、实体类等
     *
     * @param key 缓存的键值
     * @param value 缓存的值
     */
    public <T> void setCacheObject(final String key, final T value)
    {
        if (useRedis())
        {
            redisTemplate.opsForValue().set(key, value);
            return;
        }
        memory.put(key, new CacheEntry(value, null));
    }

    /**
     * 缓存基本的对象，Integer、String、实体类等
     *
     * @param key 缓存的键值
     * @param value 缓存的值
     * @param timeout 时间
     * @param timeUnit 时间颗粒度
     */
    public <T> void setCacheObject(final String key, final T value, final Integer timeout, final TimeUnit timeUnit)
    {
        if (useRedis())
        {
            redisTemplate.opsForValue().set(key, value, Duration.of(timeout, timeUnit.toChronoUnit()));
            return;
        }
        long ttlMillis = timeout == null ? 0 : timeUnit.toMillis(timeout);
        memory.put(key, new CacheEntry(value, ttlMillis > 0 ? System.currentTimeMillis() + ttlMillis : null));
    }

    /**
     * 设置有效时间
     *
     * @param key Redis键
     * @param timeout 超时时间
     * @return true=设置成功；false=设置失败
     */
    public boolean expire(final String key, final long timeout)
    {
        return expire(key, timeout, TimeUnit.SECONDS);
    }

    /**
     * 设置有效时间
     *
     * @param key Redis键
     * @param timeout 超时时间
     * @param unit 时间单位
     * @return true=设置成功；false=设置失败
     */
    public boolean expire(final String key, final long timeout, final TimeUnit unit)
    {
        if (useRedis())
        {
            return redisTemplate.expire(key, Duration.of(timeout, unit.toChronoUnit()));
        }
        CacheEntry entry = memory.computeIfPresent(key, (k, old) -> {
            if (isExpired(old))
            {
                return null;
            }
            return new CacheEntry(old.value, System.currentTimeMillis() + unit.toMillis(timeout));
        });
        return entry != null;
    }

    /**
     * 获取有效时间
     *
     * @param key Redis键
     * @return 有效时间
     */
    public long getExpire(final String key)
    {
        if (useRedis())
        {
            return redisTemplate.getExpire(key);
        }
        CacheEntry entry = memory.get(key);
        if (entry == null || isExpired(entry))
        {
            memory.remove(key);
            return -2L;
        }
        if (entry.expireAt == null)
        {
            return -1L;
        }
        return Math.max(0L, (entry.expireAt - System.currentTimeMillis()) / 1000L);
    }

    /**
     * 判断 key是否存在
     *
     * @param key 键
     * @return true 存在 false不存在
     */
    public Boolean hasKey(String key)
    {
        if (useRedis())
        {
            return redisTemplate.hasKey(key);
        }
        CacheEntry entry = memory.get(key);
        if (entry == null)
        {
            return false;
        }
        if (isExpired(entry))
        {
            memory.remove(key, entry);
            return false;
        }
        return true;
    }

    /**
     * 获得缓存的基本对象。
     *
     * @param key 缓存键值
     * @return 缓存键值对应的数据
     */
    public <T> T getCacheObject(final String key)
    {
        if (useRedis())
        {
            ValueOperations<String, T> operation = redisTemplate.opsForValue();
            return operation.get(key);
        }
        CacheEntry entry = memory.get(key);
        if (entry == null)
        {
            return null;
        }
        if (isExpired(entry))
        {
            memory.remove(key, entry);
            return null;
        }
        return (T) entry.value;
    }

    /**
     * 删除单个对象
     *
     * @param key
     */
    public boolean deleteObject(final String key)
    {
        if (useRedis())
        {
            return redisTemplate.delete(key);
        }
        return memory.remove(key) != null;
    }

    /**
     * 删除集合对象
     *
     * @param collection 多个对象
     * @return
     */
    public boolean deleteObject(final Collection collection)
    {
        if (useRedis())
        {
            return redisTemplate.delete(collection) > 0;
        }
        if (collection == null)
        {
            return false;
        }
        boolean removed = false;
        for (Object key : collection)
        {
            removed |= memory.remove(key) != null;
        }
        return removed;
    }

    /**
     * 缓存List数据
     *
     * @param key 缓存的键值
     * @param dataList 待缓存的List数据
     * @return 缓存的对象
     */
    public <T> long setCacheList(final String key, final List<T> dataList)
    {
        if (useRedis())
        {
            Long count = redisTemplate.opsForList().rightPushAll(key, dataList);
            return count == null ? 0 : count;
        }
        List<T> copy = new ArrayList<>(dataList == null ? Collections.emptyList() : dataList);
        memory.put(key, new CacheEntry(copy, null));
        return copy.size();
    }

    /**
     * 获得缓存的list对象
     *
     * @param key 缓存的键值
     * @return 缓存键值对应的数据
     */
    public <T> List<T> getCacheList(final String key)
    {
        if (useRedis())
        {
            return redisTemplate.opsForList().range(key, 0, -1);
        }
        Object value = getCacheObject(key);
        return value == null ? Collections.emptyList() : new ArrayList<>((List<T>) value);
    }

    /**
     * 缓存Set
     *
     * @param key 缓存键值
     * @param dataSet 缓存的数据
     * @return 缓存数据的对象
     */
    public <T> BoundSetOperations<String, T> setCacheSet(final String key, final Set<T> dataSet)
    {
        if (useRedis())
        {
            BoundSetOperations<String, T> setOperation = redisTemplate.boundSetOps(key);
            Iterator<T> it = dataSet.iterator();
            while (it.hasNext())
            {
                setOperation.add(it.next());
            }
            return setOperation;
        }
        memory.put(key, new CacheEntry(new java.util.HashSet<>(dataSet), null));
        return null;
    }

    /**
     * 获得缓存的set
     *
     * @param key
     * @return
     */
    public <T> Set<T> getCacheSet(final String key)
    {
        if (useRedis())
        {
            return redisTemplate.opsForSet().members(key);
        }
        Object value = getCacheObject(key);
        return value == null ? Collections.emptySet() : new java.util.HashSet<>((Set<T>) value);
    }

    /**
     * 缓存Map
     *
     * @param key
     * @param dataMap
     */
    public <T> void setCacheMap(final String key, final Map<String, T> dataMap)
    {
        if (useRedis())
        {
            if (dataMap != null)
            {
                redisTemplate.opsForHash().putAll(key, dataMap);
            }
            return;
        }
        if (dataMap != null)
        {
            memory.put(key, new CacheEntry(new ConcurrentHashMap<>(dataMap), null));
        }
    }

    /**
     * 获得缓存的Map
     *
     * @param key
     * @return
     */
    public <T> Map<String, T> getCacheMap(final String key)
    {
        if (useRedis())
        {
            return redisTemplate.opsForHash().entries(key);
        }
        Object value = getCacheObject(key);
        return value == null ? Collections.emptyMap() : new ConcurrentHashMap<>((Map<String, T>) value);
    }

    /**
     * 往Hash中存入数据
     *
     * @param key Redis键
     * @param hKey Hash键
     * @param value 值
     */
    public <T> void setCacheMapValue(final String key, final String hKey, final T value)
    {
        if (useRedis())
        {
            redisTemplate.opsForHash().put(key, hKey, value);
            return;
        }
        synchronized (memory)
        {
            CacheEntry entry = memory.get(key);
            if (entry == null || !(entry.value instanceof Map))
            {
                entry = new CacheEntry(new ConcurrentHashMap<String, T>(), null);
                memory.put(key, entry);
            }
            ((Map<String, T>) entry.value).put(hKey, value);
        }
    }

    /**
     * 获取Hash中的数据
     *
     * @param key Redis键
     * @param hKey Hash键
     * @return Hash中的对象
     */
    public <T> T getCacheMapValue(final String key, final String hKey)
    {
        if (useRedis())
        {
            HashOperations<String, String, T> opsForHash = redisTemplate.opsForHash();
            return opsForHash.get(key, hKey);
        }
        Object value = getCacheObject(key);
        return value instanceof Map ? ((Map<String, T>) value).get(hKey) : null;
    }

    /**
     * 获取多个Hash中的数据
     *
     * @param key Redis键
     * @param hKeys Hash键集合
     * @return Hash对象集合
     */
    public <T> List<T> getMultiCacheMapValue(final String key, final Collection<Object> hKeys)
    {
        if (useRedis())
        {
            return redisTemplate.opsForHash().multiGet(key, hKeys);
        }
        Object value = getCacheObject(key);
        List<T> result = new ArrayList<>();
        if (value instanceof Map)
        {
            Map<String, T> map = (Map<String, T>) value;
            for (Object hKey : hKeys)
            {
                result.add(map.get(String.valueOf(hKey)));
            }
        }
        return result;
    }

    /**
     * 删除Hash中的某条数据
     *
     * @param key Redis键
     * @param hKey Hash键
     * @return 是否成功
     */
    public boolean deleteCacheMapValue(final String key, final String hKey)
    {
        if (useRedis())
        {
            return redisTemplate.opsForHash().delete(key, hKey) > 0;
        }
        Object value = getCacheObject(key);
        return value instanceof Map && ((Map<?, ?>) value).remove(hKey) != null;
    }

    /**
     * 获得缓存的基本对象列表（支持 * 与 ? 通配符）
     *
     * @param pattern 字符串前缀
     * @return 对象列表
     */
    public Collection<String> keys(final String pattern)
    {
        if (useRedis())
        {
            return redisTemplate.keys(pattern);
        }
        String regex = Pattern.quote(pattern == null ? "*" : pattern)
                .replace("*", "\\E.*\\Q")
                .replace("?", "\\E.\\Q");
        Pattern compiled = Pattern.compile("^" + regex + "$");
        List<String> matched = new ArrayList<>();
        Iterator<Map.Entry<String, CacheEntry>> iterator = memory.entrySet().iterator();
        while (iterator.hasNext())
        {
            Map.Entry<String, CacheEntry> item = iterator.next();
            if (isExpired(item.getValue()))
            {
                iterator.remove();
                continue;
            }
            if (compiled.matcher(item.getKey()).matches())
            {
                matched.add(item.getKey());
            }
        }
        return matched;
    }

    private static boolean isExpired(CacheEntry entry)
    {
        return entry.expireAt != null && entry.expireAt <= System.currentTimeMillis();
    }

    private static final class CacheEntry
    {
        private final Object value;
        private final Long expireAt;

        private CacheEntry(Object value, Long expireAt)
        {
            this.value = value;
            this.expireAt = expireAt;
        }
    }
}
