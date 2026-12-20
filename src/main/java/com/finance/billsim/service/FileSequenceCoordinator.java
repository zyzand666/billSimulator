package com.finance.billsim.service;

import com.finance.billsim.domain.FileJobRecord;
import com.finance.billsim.persistence.mapper.FileMapper;
import java.time.LocalDate;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Service;

/**
 * 按 `(fileType, businessDate, formatVersion)` 串行化批量文件序号分配与作业落库。
 *
 * <p><b>职责契约：</b>并发边界：本类协调 `FileGenerationService` 与 `ReconciliationService`
 * 对 `sim_file_job.sequence_no` 的分配与写入，消除多个并发生成或导入请求同时读取相同
 * `MAX(sequence_no) + 1` 导致的唯一键冲突。
 * <p><b>结构说明：</b>按文件类型、营业日与版本号构造细粒度锁键，在锁内完成查序号与插作业。
 * <p><b>关键不变量：</b>同一 `(fileType, businessDate, formatVersion)` 组合下并发请求获得严格递增序号。
 */
@Service
public class FileSequenceCoordinator {
    private final FileMapper fileMapper;
    private final ConcurrentHashMap<String, Object> keyLocks =
        new ConcurrentHashMap<String, Object>();

    /**
     * 构造批量文件序号协调器。
     *
     * @param fileMapper 批量文件持久化接口。
     */
    public FileSequenceCoordinator(FileMapper fileMapper) {
        this.fileMapper = fileMapper;
    }

    /**
     * 为批量文件作业分配下一个当日序号并立即持久化作业记录。
     *
     * <p>实现要点：按 `(fileType, businessDate, formatVersion)` 加锁，保证查询最大序号与插入
     * `sim_file_job` 形成原子临界区，不同文件类型或不同日期之间不互相阻塞。
     *
     * @param job 待写入的文件作业记录（需已填充 `fileType`、`businessDate`、`formatVersion`）。
     *
     * @return 分配并回填到 `job.sequenceNo` 的序号。
     */
    public int allocateAndInsertJob(FileJobRecord job) {
        String key = job.getFileType()
            + "|" + job.getBusinessDate()
            + "|" + job.getFormatVersion();
        Object lock = keyLocks.computeIfAbsent(key, ignored -> new Object());
        synchronized (lock) {
            int sequenceNo = fileMapper.findNextSequence(
                job.getFileType(),
                job.getBusinessDate(),
                job.getFormatVersion()
            );
            job.setSequenceNo(sequenceNo);
            fileMapper.insertJob(job);
            return sequenceNo;
        }
    }
}
