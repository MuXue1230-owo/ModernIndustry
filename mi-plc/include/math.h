#ifndef MI_MATH_H
#define MI_MATH_H
float fabsf(float value);
float sqrtf(float value);
float roundf(float value);
static inline float fminf(float x, float y) { return x < y ? x : y; }
static inline float fmaxf(float x, float y) { return x > y ? x : y; }
#endif
