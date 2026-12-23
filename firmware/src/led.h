#ifndef __ZKC_LED_H__
#define __ZKC_LED_H__

#include "board.h"

typedef enum {
    LED_OFF = 0,
    LED_ADVERTISING,   /* blue slow blink */
    LED_CONNECTED,     /* green solid */
    LED_TRANSFER,      /* cyan fast blink */
    LED_DISPLAY,       /* red solid */
    LED_SUCCESS,       /* green solid, then back to state */
    LED_ERROR          /* red fast blink, then back to state */
} led_pattern_t;

#if BOARD_HAS_RGB_LED
void led_init(void);
void led_set_pattern(led_pattern_t pattern);
void led_set_connected(int connected);
void led_task(void);
#else
/* Inline no-ops let the compiler remove LED calls on boards without LEDs. */
static inline void led_init(void) {}
static inline void led_set_pattern(led_pattern_t pattern) { (void)pattern; }
static inline void led_set_connected(int connected) { (void)connected; }
static inline void led_task(void) {}
#endif

#endif
