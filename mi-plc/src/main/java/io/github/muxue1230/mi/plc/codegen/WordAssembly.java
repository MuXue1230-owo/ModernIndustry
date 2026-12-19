package io.github.muxue1230.mi.plc.codegen;

import io.github.muxue1230.mi.plc.Target;

/** 编译期的 32 位整数操作。只生成普通汇编，运行时没有额外指令或宿主回调。 */
abstract class WordAssembly {
    // 两个参数、符号、指数、尾数和一个临时字。每个入口独占自己的帧。
    enum Word { A, B, S, T, E, F, M, N, P }
    enum Test { EQ, NE, LT, GE, LO, HS }

    private final StringBuilder source = new StringBuilder();
    private int serial;
    final Target target;

    WordAssembly(Target target) { this.target = target; }

    final void emit(String line) { source.append(line).append('\n'); }
    final String source() { return source.toString(); }
    final String label() { return "sf_" + serial++; }
    final void mark(String label) { emit(label + ":"); }
    final void entry(String name) {
        emit(".global " + name);
        mark(name);
    }

    abstract void enter(boolean binary);
    abstract void finish();
    abstract void jump(String label);
    abstract void fault(int service);
    abstract void set(Word dst, int value);
    abstract void copy(Word dst, Word src);
    abstract void shift(Word dst, Word src, int left);
    abstract void low(Word dst, Word src, int mask);
    abstract void odd(Word src, boolean expected, String label);
    /** 只用于已知范围 1..255 的循环计数。 */
    abstract void countDown(Word counter, String loop);
    abstract void bitClear(Word src, int index, String label);
    abstract void lowClear(Word src, int count, String label);
    abstract void math(Word dst, boolean add, Word src, int constant);
    abstract void branch(Word lhs, Test test, Word rhs, int constant, String label);
    /** 两个输入都在 0..255 内，可以直接比较低字。 */
    abstract void byteBranch(Word lhs, Test test, Word rhs, int constant, String label);

    final void add(Word dst, Word src) { math(dst, true, src, 0); }
    final void add(Word dst, int value) { math(dst, true, null, value); }
    final void sub(Word dst, Word src) { math(dst, false, src, 0); }
    final void branch(Word lhs, Test test, Word rhs, String label) { branch(lhs, test, rhs, 0, label); }
    final void branch(Word lhs, Test test, int value, String label) { branch(lhs, test, null, value, label); }
    final void byteBranch(Word lhs, Test test, Word rhs, String label) { byteBranch(lhs, test, rhs, 0, label); }
    final void byteBranch(Word lhs, Test test, int value, String label) { byteBranch(lhs, test, null, value, label); }
}
