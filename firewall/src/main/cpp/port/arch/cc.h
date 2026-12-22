/* lwIP port for libadzfwd: NO_SYS, one thread, malloc-backed. */
#ifndef ADZERO_LWIP_CC_H
#define ADZERO_LWIP_CC_H
#include <stdio.h>
#include <stdlib.h>
#define LWIP_PLATFORM_DIAG(x) do { } while (0)
/* An lwIP assert is a bug in our use of it: fail loudly instead of corrupting state. */
#define LWIP_PLATFORM_ASSERT(x) do { fprintf(stderr, "lwip assert: %s (%s:%d)\n", x, __FILE__, __LINE__); abort(); } while (0)
#define LWIP_RAND() ((u32_t)arc4random())
#define LWIP_TIMEVAL_PRIVATE 0
/* Our files include the system's htons and friends; lwIP uses its lwip_htons internally. */
#define LWIP_DONT_PROVIDE_BYTEORDER_FUNCTIONS 1
#endif
