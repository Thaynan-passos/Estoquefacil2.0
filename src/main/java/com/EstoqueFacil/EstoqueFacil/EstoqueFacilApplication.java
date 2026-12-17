package com.EstoqueFacil.EstoqueFacil;


import com.EstoqueFacil.EstoqueFacil.portable.PortableLoadBalancer;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
@ConfigurationPropertiesScan
public class EstoqueFacilApplication  {

	public static void main(String[] args) throws Exception {
		if (PortableLoadBalancer.isRequested(args)) {
			PortableLoadBalancer.main(args);
			return;
		}
		SpringApplication.run(EstoqueFacilApplication.class, args);
	}

}

