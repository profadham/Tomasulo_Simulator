# MIPS64 Tomasulo Simulator

CSEN 702 Microprocessors · Winter 2026

A JavaFX application for stepping through the same MIPS-style program with Tomasulo scheduling or a regular five-stage in-order pipeline. Both modes share the instruction model, operation semantics, register initialization, predictor, and data memory hierarchy.

## Build and run

Use JDK 21 or newer and Maven 3.9 or newer. Check that `mvn -v` reports the intended JDK. The Maven project targets Java 21 and uses JavaFX 21, FXML, CSS, and JUnit 5. For IntelliJ IDEA, open or import `pom.xml` as a Maven project.

```sh
mvn test
mvn javafx:run
```

To run the bundled loop from the console after compiling:

```sh
java -cp target/classes simulator.LoopDemo
```

### Using the dashboard

1. Choose **Open Assembly** for a text file, or **Load Example** for the assignment loop and its initial values.
2. In **Configuration**, set each opcode's execution latency, each station and buffer count, cache and main-memory parameters, and initial values. **Apply and Reset** validates the settings and starts a fresh run at cycle 0.
3. Select an execution **Mode**. Changing modes restores the loaded program and initial state.
4. Use **Start** or **Reset** to return to cycle 0, **Next Cycle** to step, or **Run** and **Pause** to control auto-run. Auto-run stops when the model drains or reports a fault.
5. Inspect the program, dynamic timing history, and fetch queue in **Instruction flow**. The other tabs show stations/buffers or pipeline latches, both register files, cache lines and backing bytes, and branch predictor state. The status bar shows the current CDB result in Tomasulo mode. Flushed rows stay visible in the instruction history.

Custom initialization is retained when another assembly file is opened. Opening another file clears the bundled example's default initialization if it is still in use.

### Assembly and initialization

| Instructions | Operand format |
| --- | --- |
| `ADD.D SUB.D MUL.D DIV.D ADD.S SUB.S MUL.S DIV.S` | `Fd, Fs, Ft` |
| `ADDI SUBI` | `Rd, Rs, #immediate` |
| `LW LD SW SD` | `Rt, offset(Rbase)` |
| `L.S L.D S.S S.D` | `Ft, offset(Rbase)` |
| `BEQ BNE` | `Rs, Rt, label` |
| `BNEZ` | `Rs, label` |

Opcodes, registers, and label references are case-insensitive. Registers are `R0`–`R31` and `F0`–`F31`. Labels can occupy a line or precede an instruction. Immediates and offsets accept signed decimal and signed `0x` hexadecimal values, with an optional `#` prefix. Comments start with `;`, `//`, or a `#` that does not start a numeric literal. Parser errors identify the source line.

Enter initialization in the configuration editor or load a text file. Use one location, type, and value per line:

```text
R4 long 16
F4 double 2.0
F6 float 1.0
@0 double 3.0
@8 long 9007199254740993
@16 word -1
@20 byte 0x7f
```

Integer registers use `long`. FP registers use `float` or `double`. Memory locations use `@byteAddress` and support `byte`, `word`, `long`, `float`, and `double`. Byte and word initialization write the low 8 or 32 bits. A later entry can replace a register value or overlapping memory bytes. Unspecified registers and memory start at zero. `R0` always reads zero and can never acquire a producer tag. `F0` is writable.

### Assignment loop

The [assembly](src/main/resources/examples/loop.asm) initializes R1 to 0 and R2 to 32. Each loop iteration loads a double, calculates `2x + 1`, stores the double, and increments R1 by eight. The [initialization file](src/main/resources/examples/loop.init) provides F4 = 2, F6 = 1, and the four input doubles.

Both modes complete 26 correct-path dynamic instructions, leave R1 = R2 = 32, F0 = 4, F2 = 9, and store `[3, 5, 7, 9]` at addresses 0, 8, 16, and 24. From a cold predictor the branch outcomes are taken, taken, taken, then not taken. The predictions are not taken, taken, taken, then taken.

| Default configuration | Cycles | Completed | CPI | Cache hits / misses |
| --- | ---: | ---: | ---: | ---: |
| Tomasulo | 61 | 26 | 2.35 | 4 / 4 |
| Regular pipeline | 113 | 26 | 4.35 | 4 / 4 |

CPI counts every elapsed cycle, including stalls and recovery, divided by correct-path completions. The modes have different execution hardware, so the cycle counts compare these particular simulator configurations.

## Implementation and policies

### Instruction timing and hazards

- Each static instruction occupies four bytes from PC 0. Each fetch creates a distinct dynamic ID and timing record, including repeated loop instructions. Fetch can advance by one instruction per cycle in either mode. Tomasulo can fetch and issue on cycle 1 and uses a FIFO that can accumulate behind a stalled head. The regular pipeline's queue is the one-entry IF/ID latch.
- Each configured Tomasulo slot owns an execution timer. FP add/sub, FP multiply/divide, integer, branch, load, and store slots are configured independently. One in-order issue or activation is allowed per cycle. All operands are captured before destination renaming. RAW waits follow producer tags, WAR reads retain their captured values, and an older result cannot replace a newer Qi mapping. Producer identity combines the slot label and dynamic ID.
- Tomasulo selects the oldest pending dynamic result before work advances that cycle. At most one CDB result publishes per cycle. On issue and activation, operand capture reads after publication, giving those instructions the same-cycle result while preserving any newer rename. Previously issued stations see that result in their next cycle's readiness checks. A producer slot occupied at cycle start is unavailable for issue that cycle. With latency 2, an ADD issued at 1 executes at 2–3 and publishes at 4. An already-issued dependent two-cycle SUB executes at 5–6 and publishes at 7 if the bus is free.
- The regular pipeline updates WB, MEM, EX, ID, and IF in that order. Adjacent stages overlap and each instruction advances through at most one stage per cycle. WB writes before ID reads. ID stalls on unresolved older register writers until WB, with no forwarding from EX or MEM. EX and MEM can take multiple cycles and backpressure can hold the following stages. Every correct-path instruction drains through WB for the regular pipeline's completion count, with register write-back only for writing instructions.
- The Tomasulo timing table's execution range for memory instructions covers the data-cache access. Address preparation occurs in the queue before the recorded issue cycle. In the regular pipeline, the EX range covers address preparation and the MEM range covers the cache segments. Tomasulo branches finish in their resolution cycle and stores finish on their last memory cycle. Both bypass the CDB.

### Addressing and cache

- Memory is byte-addressable and big-endian. The address unit checks overflow when computing captured base plus offset. Loads and stores require 4- or 8-byte natural alignment, according to opcode. The entire range is checked before a request reaches the cache. Invalid addresses stop execution with a cycle error, and Reset restores the original state.
- LW sign-extends 32 bits, SW truncates to 32 bits, and LD/SD transfer all 64 bits. FP values travel as raw bits. Single precision uses Java `float` operations with zeroed upper bits, and double precision uses Java `double`. A precision-specific operation interprets the bits at its own width. Java IEEE 754 behavior applies to FP division by zero.
- Both modes use 64-bit two's-complement wrapping arithmetic for course-style ADDI/SUBI. Immediate encodings, MIPS word-sized overflow traps, and precise exceptions are outside the simulated ISA.
- The data cache starts empty. It is fully associative with LRU eviction, write allocation, and write-through stores. The block tag is `address / blockSize`. The byte offset is `address % blockSize`. The last partial backing block is zero-padded in cache.
- After address preparation, the single memory port services one request at a time. Each touched block charges the hit latency plus the miss penalty when absent. The first segment counts its start cycle. The next segment begins counting on the following cycle. At each segment's completion, a miss fills the block and a store updates the cache and backing bytes. Loads accumulate segment bytes immediately, so an access can span more blocks than the cache can hold.
- Following Lecture 13 slides 26–34, Tomasulo prepares the address of the queue head before allocating a load or store buffer. A pending base shows **Waiting for address**. A base received on the CDB can begin address preparation in that cycle. The configured load or store opcode latency counts from the first cycle with a ready base, and the completed address is retained while issue stalls.
- `MemoryHazardDetector` checks the half-open byte range of the head instruction against older active buffers. A load checks stores for RAW. A store checks loads for WAR and stores for WAW. The detector accounts for overlapping accesses of different widths. The head stays unissued and retries every cycle until the hazard clears. A load buffer stays active through CDB write-back. The queue and timing tables display the stall reason.
- At the cache port, Tomasulo picks the oldest eligible buffered request and repeats the overlap check as a safeguard. A store also needs its data operand. Non-conflicting buffered requests can access the cache out of order. The regular pipeline reaches memory in program order.

### Branch prediction and recovery

Each static branch has a 2-bit saturating counter initialized to 1 (weakly not taken). The predictor takes at 2–3 and trains when a correct-path branch resolves. Only one unresolved branch selects a predicted path at a time.

Lecture 13 (slides 3, 9–11, and 14–16) shows an array loop ending in `SUBI R1, R1, 8` and `BNEZ R1, LOOP`. The lecture's example handles integer operations outside its Tomasulo stations. The project handout explicitly puts integer instructions into the architecture, so this simulator issues SUBI to an integer station and broadcasts its result on the CDB. BNEZ uses R0 as its implicit second operand. The branch station waits for the SUBI producer tag and resolves taken when the updated R1 is nonzero. The comparison updates the branch predictor and fetch path without producing a register result. Earlier load and store buffers retain the base operand they captured for the current iteration.

Tomasulo predicts when a branch activates. Younger predicted-path arithmetic and branch instructions may reserve slots tentatively. Operand capture, renaming, execution, and bus requests wait for activation on the correct path. A load or store at the queue head waits for branch resolution before preparing its address and attempting to issue. Fetch stops at the next branch until that branch can activate. A correct prediction releases reservations in order at one activation per cycle, starting after resolution. A misprediction flushes the tentative reservations and queued younger instructions, preserves older work, and redirects fetch for the following cycle. A fetch earlier in that resolution cycle is included in the flush if it was on the wrong path.

The regular pipeline predicts when the branch reaches IF/ID, or at decode if an older unresolved branch prevented prediction on fetch. Branches resolve in EX. On a misprediction it flushes the younger IF/ID entry and fetches the actual path on the following cycle. The in-order EX stage keeps younger work from reaching data memory or write-back during speculation.

The Tomasulo reservation policy models the handout's request to flush incorrectly issued instructions without speculative execution. TA acceptance of this interpretation and of the regular pipeline's no-forwarding baseline remains unconfirmed. Instruction caching, a reorder buffer, exceptions/interrupts, and backward stepping are outside the implementation.

## Code structure and development sequence

1. Built the static instruction records, two-pass parser, byte-addressed instruction memory, and dynamic instruction state.
2. Built register operands, producer tags, functional timers, station groups, and oldest-first CDB arbitration. Verified exact arithmetic and hazard timing before GUI integration.
3. Added byte-addressable memory, segmented cache requests, and dynamic memory ordering.
4. Added 2-bit branch prediction, tentative issue, flush, and loop execution.
5. Added the in-order pipeline and checked its overlap and final architectural results.
6. Exposed immutable post-cycle snapshots and wired the JavaFX dashboard and configuration dialog to the processor.

The simulating packages under `model` contain no JavaFX code. Static instructions are sealed records. Station groups use configured lists of a single station type, whose state tracks operands, functional timing, and optional effective address. One functional-unit implementation dispatches operation semantics by opcode. Each engine is rebuilt on reset or mode change. The snapshot API exposes values and immutable lists instead of model references.

```mermaid
classDiagram
    Processor *-- Run
    Processor *-- ExecutionEngine
    ExecutionEngine <|.. TomasuloEngine
    ExecutionEngine <|.. RegularPipelineEngine
    Run *-- InstructionMemory
    Run *-- InstructionInstance
    Run *-- RegisterFile
    Run *-- BranchPredictor
    Run *-- MemoryUnit
    InstructionInstance --> Instruction
    InstructionMemory o-- Instruction
    TomasuloEngine *-- Station
    TomasuloEngine *-- CommonDataBus
    TomasuloEngine *-- BranchContext
    TomasuloEngine *-- MemoryHazardDetector
    TomasuloEngine ..> AddressUnit
    RegularPipelineEngine *-- PipelineLatch
    RegularPipelineEngine *-- BranchContext
    Station *-- Operand
    Station *-- FunctionalUnit
    PipelineLatch *-- FunctionalUnit
    MemoryUnit *-- Cache
    MemoryUnit *-- MainMemory
    SimulatorController --> Processor
    SimulatorController --> SimulationSnapshot
```

## Verification

`mvn verify` ran 35 JUnit 5 cases with zero failures or errors. The build was verified using OpenJDK 26 with `--release 21` and JavaFX 21. The console loop produced the cycle, CPI, and memory values shown above.

| Test class | What it checks |
| --- | --- |
| `ParserTest` | Labels, register classes, comments and immediates, source-line errors, and invalid forms |
| `TomasuloArithmeticTest` | S/D precision, exact 64-bit integer values, RAW/WAR/WAW, self-read, FIFO exhaustion, slot reuse, R0/F0, one-result CDB arbitration, and simultaneous issue and write-back |
| `MemoryTest` | All access widths and FP formats, sign extension and truncation, address readiness and latency before FIFO issue, alignment/bounds, LRU, write policies, cache latency, cross-block transfers exceeding capacity, mixed-width RAW/WAR/WAW issue stalls, and out-of-order access for disjoint buffers |
| `BranchAndPipelineTest` | Predictor saturation, both directions of misprediction, correct-path activation, queued and tentative flush, older work preservation, loop IDs and timing, the Lecture 13 SUBI/BNEZ dependency and array writes in both modes, pipeline overlap and stalls, reset, mode switch, snapshot isolation, and drain at predicted end-of-program |
