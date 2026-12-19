#ifndef MI_STDARG_H
#define MI_STDARG_H
#include <stdint.h>
#include <stddef.h>

/* Extra arguments are promoted to word slots in the caller's frame.
 * MI float arguments remain binary32. An exhausted va_list traps on use. */
typedef struct { uint32_t *next; unsigned remaining; } va_list;
#define va_start(ap, last) ((ap).next = __mi_va_words, (ap).remaining = __mi_va_count)
#define va_copy(dst, src) ((dst) = (src))
#define va_end(ap) ((ap).next = NULL, (ap).remaining = 0)
#define va_arg(ap, type) (*(type *)__mi_take_arg(&(ap)))

static inline void *__mi_take_arg(va_list *ap) {
    if (!ap->remaining) return NULL;
    --ap->remaining;
    return ap->next++;
}

#endif
