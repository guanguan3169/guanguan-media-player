package com.github.catvod.crawler.js;

import com.whl.quickjs.wrapper.JSCallFunction;
import com.whl.quickjs.wrapper.JSFunction;
import com.whl.quickjs.wrapper.JSObject;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;

public class Async {

    private final Result future;

    private final JSCallFunction success = new JSCallFunction() {
        @Override
        public Object call(Object... args) {
            future.complete(args != null && args.length > 0 ? args[0] : null);
            return null;
        }
    };

    private final JSCallFunction error = new JSCallFunction() {
        @Override
        public Object call(Object... args) {
            String msg = args != null && args.length > 0 && args[0] != null ? args[0].toString() : "";
            future.completeExceptionally(new Exception(msg));
            return null;
        }
    };

    public static Result run(JSObject object, String name, Object[] args) {
        return new Async().call(object, name, args);
    }

    private Async() {
        this.future = new Result();
    }

    private Result call(JSObject object, String name, Object[] args) {
        JSFunction function = object.getJSFunction(name);
        if (function == null) return empty();
        try {
            Object result = function.call(args);
            if (result instanceof JSObject) then((JSObject) result);
            else future.complete(result);
        } catch (Throwable t) {
            future.completeExceptionally(t);
        } finally {
            function.release();
        }
        return future;
    }

    private Result empty() {
        future.markMissing();
        future.complete(null);
        return future;
    }

    private void then(JSObject promise) {
        JSFunction then = promise.getJSFunction("then");
        if (then == null) {
            future.complete(promise);
        } else {
            consume(then, success);
            consume(promise.getJSFunction("catch"), error);
        }
    }

    private void consume(JSFunction function, JSCallFunction callback) {
        if (function == null) return;
        try {
            function.call(callback);
        } finally {
            function.release();
        }
    }

    public static class Result {
        private final CountDownLatch latch = new CountDownLatch(1);
        // SYMPL 1.13：完成只认第一次。超时/销毁后迟到的 resolve、销毁时
        // 主动 fail、正常回调三方竞态，谁先到谁生效，其余安全丢弃。
        private final AtomicBoolean done = new AtomicBoolean(false);
        private Object value;
        private Throwable error;
        private boolean missing;

        void complete(Object value) {
            if (!done.compareAndSet(false, true)) return;
            this.value = value;
            latch.countDown();
        }

        void markMissing() {
            this.missing = true;
        }

        /** 源里没有这个方法 */
        public boolean isMissing() {
            return missing;
        }

        void completeExceptionally(Throwable error) {
            if (!done.compareAndSet(false, true)) return;
            this.error = error;
            latch.countDown();
        }

        /** spider 销毁时唤醒等待者，不让 latch 干等到超时 */
        public void fail(Throwable error) {
            completeExceptionally(error);
        }

        public Object get() throws Exception {
            latch.await();
            if (error != null) {
                if (error instanceof Exception) throw (Exception) error;
                throw new Exception(error);
            }
            return value;
        }

        /** 带超时等待：源 Promise 永不 resolve 时不能让首页无限骨架屏 */
        public Object get(long timeoutMs) throws Exception {
            if (!latch.await(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                throw new java.util.concurrent.TimeoutException(
                        "源方法 " + (timeoutMs / 1000) + " 秒未返回（Promise 未 resolve，可能卡在异步请求/定时器）");
            }
            if (error != null) {
                if (error instanceof Exception) throw (Exception) error;
                throw new Exception(error);
            }
            return value;
        }
    }
}
