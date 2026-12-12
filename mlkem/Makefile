# Low-memory ML-KEM: library, unit tests, vector runner, constant-time check.
#   make            build everything
#   make test       unit tests + all database vectors, both r-hat modes
#   make ctcheck    constant-time check under Valgrind
#   make kpi        stack / RAM / code size / speed, writes report/KPI.md
#   make report     full run, writes report/REPORT.md and report/KPI.md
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

# ---- KPI: stack, RAM, code size, performance --------------------------------
KPI_ITERS ?= 2000
PYTHON    ?= python3
# Cortex-M4 cross-compile (compiled only, never linked or run). Override
# ARM_CC to use another toolchain; the target is skipped if it is missing.
ARM_CC    ?= clang --target=thumbv7em-none-eabi -mcpu=cortex-m4 -mthumb
ARM_FLAGS := -Os -std=c99 -ffreestanding -fno-common -ffunction-sections \
             -Wall -Wextra -Werror -Iinclude -Isrc -Itests/stubs -fstack-usage
M4 := $(B)/m4

$(B)/kpi_bench: tests/kpi_bench.c tests/bench_common.h $(B)/libmlkem.a
	$(CC) $(CFLAGS) -DMODE_NAME='"recompute"' -DKPI_CFLAGS='"$(OPT)"' $< -L$(B) -lmlkem -lpthread -o $@
$(B)/kpi_bench_balanced: tests/kpi_bench.c tests/bench_common.h $(B)/libmlkem_balanced.a
	$(CC) $(CFLAGS) -DMODE_NAME='"balanced"' -DKPI_CFLAGS='"$(OPT)"' $< -L$(B) -lmlkem_balanced -lpthread -o $@

$(M4) $(M4)/recompute $(M4)/balanced:
	mkdir -p $@
$(M4)/%.o: src/%.c src/*.h include/mlkem.h | $(M4)
	$(ARM_CC) $(ARM_FLAGS) -c $< -o $@
define M4RULES
$(M4)/recompute/mlkem$(1).o: src/mlkem.c src/*.h include/mlkem.h | $(M4)/recompute
	$$(ARM_CC) $$(ARM_FLAGS) -DMLKEM_K=$(2) -DMLKEM_RECOMPUTE_R=1 -c $$< -o $$@
$(M4)/balanced/mlkem$(1).o: src/mlkem.c src/*.h include/mlkem.h | $(M4)/balanced
	$$(ARM_CC) $$(ARM_FLAGS) -DMLKEM_K=$(2) -DMLKEM_RECOMPUTE_R=0 -c $$< -o $$@
endef
$(foreach p,$(PS),$(eval $(call M4RULES,$(word 1,$(subst :, ,$(p))),$(word 2,$(subst :, ,$(p))))))
M4_OBJ := $(M4)/fips202.o $(M4)/arith.o \
          $(foreach m,recompute balanced,$(foreach n,512 768 1024,$(M4)/$(m)/mlkem$(n).o))

# Builds the Cortex-M4 objects if the cross compiler works, else skips them.
m4objs:
	@if echo 'int x;' | $(ARM_CC) -x c -c - -o /dev/null 2>/dev/null; then \
	  $(MAKE) --no-print-directory $(M4_OBJ); \
	else echo "note: no Cortex-M4 cross compiler ($(ARM_CC)); M4 figures skipped"; fi

kpi: $(B)/kpi_bench $(B)/kpi_bench_balanced all m4objs
	$(B)/kpi_bench --iterations $(KPI_ITERS) --out $(B)/kpi_recompute.json
	$(B)/kpi_bench_balanced --iterations $(KPI_ITERS) --out $(B)/kpi_balanced.json
	$(PYTHON) tools/kpi_report.py --bench $(B)/kpi_recompute.json $(B)/kpi_balanced.json \
	  --build $(B) --m4 $(M4) --budgets kpi_budgets.json \
	  --out-md report/KPI.md --out-json report/kpi.json

test: all $(DB)
	$(B)/unit_tests
	$(B)/run_vectors --db $(DB)
	$(B)/run_vectors_balanced --db $(DB)
	$(MAKE) --no-print-directory kpi

report: all $(B)/ct_sanity $(DB) kpi
	./make_report.sh $(B) $(DB) report/REPORT.md

clean:
	rm -rf $(B)

.PHONY: all test ctcheck report clean kpi m4objs
