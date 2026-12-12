# Low-memory ML-KEM: library, unit tests, vector runner, constant-time check.
#   make            build everything
#   make test       unit tests + all database vectors, both r-hat modes
#   make ctcheck    constant-time check under Valgrind
#   make report     full run, writes report/REPORT.md
CC      ?= cc
OPT     ?= -Os
CFLAGS  ?= $(OPT) -std=c99 -Wall -Wextra -Wpedantic -Wshadow -Werror
CFLAGS  += -Iinclude -Isrc -fstack-usage
DB      ?= ../testvectors/mlkem_vectors.sqlite
B       := build

LIBSRC_COMMON := src/fips202.c src/arith.c
PS := 512:2 768:3 1024:4

all: $(B)/libmlkem.a $(B)/libmlkem_balanced.a $(B)/unit_tests \
     $(B)/run_vectors $(B)/run_vectors_balanced $(B)/ct_check

$(B) $(B)/rec $(B)/bal $(B)/ct:
	mkdir -p $@

# Parameter-independent objects.
$(B)/%.o: src/%.c src/*.h include/mlkem.h | $(B)
	$(CC) $(CFLAGS) -c $< -o $@

# One object per parameter set and mode.
define PSRULES
$(B)/rec/mlkem$(1).o: src/mlkem.c src/*.h include/mlkem.h | $(B)/rec
	$$(CC) $$(CFLAGS) -DMLKEM_K=$(2) -DMLKEM_RECOMPUTE_R=1 -c $$< -o $$@
$(B)/bal/mlkem$(1).o: src/mlkem.c src/*.h include/mlkem.h | $(B)/bal
	$$(CC) $$(CFLAGS) -DMLKEM_K=$(2) -DMLKEM_RECOMPUTE_R=0 -c $$< -o $$@
$(B)/ct/mlkem$(1).o: src/mlkem.c src/*.h include/mlkem.h | $(B)/ct
	$$(CC) $$(CFLAGS) -O1 -g -DMLKEM_CT_TEST -DMLKEM_K=$(2) -c $$< -o $$@
$(B)/ct/sanity$(1).o: src/mlkem.c src/*.h include/mlkem.h | $(B)/ct
	$$(CC) $$(CFLAGS) -O1 -g -DMLKEM_CT_TEST -DMLKEM_CT_NO_DECLASSIFY -DMLKEM_K=$(2) -c $$< -o $$@
endef
$(foreach p,$(PS),$(eval $(call PSRULES,$(word 1,$(subst :, ,$(p))),$(word 2,$(subst :, ,$(p))))))

COMMON_OBJ := $(B)/fips202.o $(B)/arith.o
REC_OBJ := $(COMMON_OBJ) $(B)/rec/mlkem512.o $(B)/rec/mlkem768.o $(B)/rec/mlkem1024.o
BAL_OBJ := $(COMMON_OBJ) $(B)/bal/mlkem512.o $(B)/bal/mlkem768.o $(B)/bal/mlkem1024.o

$(B)/libmlkem.a: $(REC_OBJ)
	$(AR) rcs $@ $^
$(B)/libmlkem_balanced.a: $(BAL_OBJ)
	$(AR) rcs $@ $^

$(B)/unit_tests: tests/unit_tests.c $(COMMON_OBJ)
	$(CC) $(CFLAGS) $^ -o $@

$(B)/run_vectors: tests/run_vectors.c $(B)/libmlkem.a
	$(CC) $(CFLAGS) -DMODE_NAME='"recompute"' $< -L$(B) -lmlkem -lsqlite3 -lpthread -o $@
$(B)/run_vectors_balanced: tests/run_vectors.c $(B)/libmlkem_balanced.a
	$(CC) $(CFLAGS) -DMODE_NAME='"balanced"' $< -L$(B) -lmlkem_balanced -lsqlite3 -lpthread -o $@

$(B)/ct_check: tests/ct_check.c src/fips202.c src/arith.c $(B)/ct/mlkem512.o $(B)/ct/mlkem768.o $(B)/ct/mlkem1024.o
	$(CC) $(CFLAGS) -O1 -g -DMLKEM_CT_TEST $^ -o $@

# Negative control: rho left marked secret, so memcheck must report the
# (public) rejection sampling. Shows the constant-time check can see leaks.
$(B)/ct_sanity: tests/ct_check.c src/fips202.c src/arith.c $(B)/ct/sanity512.o $(B)/ct/sanity768.o $(B)/ct/sanity1024.o
	$(CC) $(CFLAGS) -O1 -g -DMLKEM_CT_TEST $^ -o $@

ctcheck: $(B)/ct_check $(B)/ct_sanity
	valgrind -q --error-exitcode=1 $(B)/ct_check

$(DB): $(DB).xz
	xz -dk $<

# Static frame sizes of the public entry points, from -fstack-usage.
$(B)/stack_usage.txt: all
	cat $(B)/rec/*.su $(B)/bal/*.su $(B)/*.su > $@

test: all $(DB)
	$(B)/unit_tests
	$(B)/run_vectors --db $(DB)
	$(B)/run_vectors_balanced --db $(DB)

report: all $(B)/ct_sanity $(DB) $(B)/stack_usage.txt
	./make_report.sh $(B) $(DB) report/REPORT.md

clean:
	rm -rf $(B)

.PHONY: all test ctcheck report clean
