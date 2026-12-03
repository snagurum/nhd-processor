package com.nhd.processor.services;

import com.nhd.processor.models.JobRunner;
import com.nhd.processor.repository.JobRunnerRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import lombok.RequiredArgsConstructor;

import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class JobRunnerService {

 
    private final JobRunnerRepository jobRunnerRepository;
    private final TickerListService tickerListService;

    @Transactional
    public JobRunner createJobRunner(JobRunner jobRunner, String tickerListName) {
        if (jobRunnerRepository.existsByName(jobRunner.getName())) {
            throw new IllegalArgumentException("JobRunner with name '" + jobRunner.getName() + "' already exists.");
        }

        tickerListService.getTickerList(tickerListName)
                .orElseThrow(() -> new IllegalArgumentException("TickerList not found with name: " + tickerListName));

        jobRunner.setTickerListName(tickerListName);
        return jobRunnerRepository.save(jobRunner);
    }

    public List<JobRunner> getAllJobRunners() {
        return jobRunnerRepository.findAll();
    }

    public Optional<JobRunner> getJobRunnerById(Long id) {
        return jobRunnerRepository.findById(id);
    }

    public Optional<JobRunner> getJobRunnerByName(String name) {
        return jobRunnerRepository.findByName(name);
    }

    @Transactional
    public JobRunner updateJobRunner(Long id, JobRunner updatedDetails, String targetTickerListName) {
        return jobRunnerRepository.findById(id)
                .map(existingRunner -> {
                    if (!existingRunner.getName().equals(updatedDetails.getName()) && 
                        jobRunnerRepository.existsByName(updatedDetails.getName())) {
                        throw new IllegalArgumentException("JobRunner with name '" + updatedDetails.getName() + "' already exists.");
                    }
                    
                    if (!existingRunner.getTickerListName().equals(targetTickerListName)) {
                        if (jobRunnerRepository.existsByTickerListName(targetTickerListName)) {
                            throw new IllegalArgumentException("TickerList '" + targetTickerListName + "' is already assigned to another runner.");
                        }
                        tickerListService.getTickerList(targetTickerListName)
                                .orElseThrow(() -> new IllegalArgumentException("TickerList not found: " + targetTickerListName));
                        existingRunner.setTickerListName(targetTickerListName);
                    }
                    existingRunner.setName(updatedDetails.getName());
                    existingRunner.setDescription(updatedDetails.getDescription());
                    existingRunner.setRules(updatedDetails.getRules());
                    
                    return jobRunnerRepository.save(existingRunner);
                })
                .orElseThrow(() -> new IllegalArgumentException("JobRunner not found with id: " + id));
    }

    @Transactional
    public void deleteJobRunner(Long id) {
        if (!jobRunnerRepository.existsById(id)) {
            throw new IllegalArgumentException("JobRunner not found with id: " + id);
        }
        jobRunnerRepository.deleteById(id);
    }
}

